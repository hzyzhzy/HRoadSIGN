# -*- coding: utf-8 -*-
"""给海报牌加「出口编号小牌」：Entity 字段 + 网络包 + 选图界面输入 + 贴图绘制。"""
import io, sys

# ================= 1) SignBlockEntity =================
P = r'src\main\java\com\hzy\lupai\block\SignBlockEntity.java'
s = io.open(P, encoding='utf-8').read()
if 'exitCode' not in s:
    old = '''    private int posterRatio = 0;
    private int posterRatio2 = 0;'''
    new = old + '''
    /** 出口编号小牌：编号文字（空 = 不显示）；位置 0=右上角 1=左上角（每侧独立） */
    private String exitCode = "";
    private String exitCode2 = "";
    private int exitCorner = 0;
    private int exitCorner2 = 0;'''
    assert old in s, 'ratio 字段锚点未匹配'
    s = s.replace(old, new, 1)

    old = '''    public void setPosterRatio(int side, int v) {
        if (side == 1) setPosterRatio2(v); else setPosterRatio(v);
    }'''
    new = old + '''

    /** 出口编号（空串 = 该侧不显示小牌） */
    public String getExitCode() { return exitCode == null ? "" : exitCode; }

    public void setExitCode(String v) { this.exitCode = v == null ? "" : v; setChanged(); }

    public String getExitCode2() { return exitCode2 == null ? "" : exitCode2; }

    public void setExitCode2(String v) { this.exitCode2 = v == null ? "" : v; setChanged(); }

    /** 出口小牌位置：0=右上角 1=左上角 */
    public int getExitCorner() { return exitCorner == 0 ? 0 : 1; }

    public void setExitCorner(int v) { this.exitCorner = v == 1 ? 1 : 0; setChanged(); }

    public int getExitCorner2() { return exitCorner2 == 0 ? 0 : 1; }

    public void setExitCorner2(int v) { this.exitCorner2 = v == 1 ? 1 : 0; setChanged(); }

    public String getExitCode(int side) { return side == 1 ? getExitCode2() : getExitCode(); }

    public void setExitCode(int side, String v) {
        if (side == 1) setExitCode2(v); else setExitCode(v);
    }

    public int getExitCorner(int side) { return side == 1 ? getExitCorner2() : getExitCorner(); }

    public void setExitCorner(int side, int v) {
        if (side == 1) setExitCorner2(v); else setExitCorner(v);
    }'''
    assert old in s, 'ratio setter 锚点未匹配'
    s = s.replace(old, new, 1)

    old = '''        tag.putInt("PosterRatio2", posterRatio2);'''
    new = '''        tag.putInt("PosterRatio2", posterRatio2);
        tag.putString("ExitCode", getExitCode());
        tag.putString("ExitCode2", getExitCode2());
        tag.putInt("ExitCorner", exitCorner);
        tag.putInt("ExitCorner2", exitCorner2);'''
    assert old in s, 'NBT 写锚点未匹配'
    s = s.replace(old, new, 1)

    old = '''        posterRatio2 = clampRatio(tag.contains("PosterRatio2") ? tag.getInt("PosterRatio2") : 0);'''
    new = old + '''
        exitCode = tag.contains("ExitCode") ? tag.getString("ExitCode") : "";
        exitCode2 = tag.contains("ExitCode2") ? tag.getString("ExitCode2") : "";
        exitCorner = tag.contains("ExitCorner") && tag.getInt("ExitCorner") == 1 ? 1 : 0;
        exitCorner2 = tag.contains("ExitCorner2") && tag.getInt("ExitCorner2") == 1 ? 1 : 0;'''
    assert old in s, 'NBT 读锚点未匹配'
    s = s.replace(old, new, 1)

    io.open(P, 'w', encoding='utf-8').write(s)
    print('SignBlockEntity: 已加 exitCode/exitCorner（左右各一套）')
else:
    print('SignBlockEntity: 已有 exitCode，跳过')

# ================= 2) PosterNet: SetPosterRatio 注册后加 SetExit =================
P2 = r'src\main\java\com\hzy\lupai\net\PosterNet.java'
s2 = io.open(P2, encoding='utf-8').read()
if 'SetExit' not in s2:
    old = '''        CHANNEL.messageBuilder(SetPosterRatio.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetPosterRatio::encode).decoder(SetPosterRatio::new)
                .consumerMainThread(SetPosterRatio::handle).add();'''
    new = old + '''
        // 出口编号小牌：选图界面改编号/位置时发这个（每侧独立）
        CHANNEL.messageBuilder(SetExit.class, nextId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetExit::encode).decoder(SetExit::new)
                .consumerMainThread(SetExit::handle).add();'''
    assert old in s2, 'SetPosterRatio 注册锚点未匹配'
    s2 = s2.replace(old, new, 1)

    # 在文件末尾最后一个 } 前插入 SetExit 类
    idx = s2.rstrip().rfind('}')
    cls = '''
    /** 客户端 → 服务端：设置海报牌某侧的出口编号小牌（编号文字 + 位置 右上/左上） */
    public static final class SetExit {
        final net.minecraft.core.BlockPos pos;
        final int side;
        final String code;
        final int corner;

        public SetExit(net.minecraft.core.BlockPos pos, int side, String code, int corner) {
            this.pos = pos;
            this.side = side == 1 ? 1 : 0;
            this.code = code == null ? "" : code;
            this.corner = corner == 1 ? 1 : 0;
        }

        static void encode(SetExit m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeByte(m.side);
            buf.writeUtf(m.code, 32);
            buf.writeByte(m.corner);
        }

        SetExit(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.side = buf.readByte() == 1 ? 1 : 0;
            this.code = buf.readUtf(32);
            this.corner = buf.readByte() == 1 ? 1 : 0;
        }

        static void handle(SetExit m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            com.hzy.lupai.Lupai.LOG.debug("SetExit pos={} side={} code='{}' corner={}",
                    m.pos, m.side, m.code, m.corner);
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof com.hzy.lupai.block.SignBlockEntity sbe)) return;
                sbe.setExitCode(m.side, m.code == null ? "" : m.code.trim());
                sbe.setExitCorner(m.side, m.corner);
                sbe.sync();
            });
            c.setPacketHandled(true);
        }
    }
'''
    s2 = s2[:idx] + cls + s2[idx:]
    io.open(P2, 'w', encoding='utf-8').write(s2)
    print('PosterNet: 已加 SetExit 包')
else:
    print('PosterNet: 已有 SetExit，跳过或需要手工检查')

# ================= 3) PosterSelectScreen: 出口编号输入框 + 位置按钮 =================
P3 = r'src\main\java\com\hzy\lupai\client\PosterSelectScreen.java'
s3 = io.open(P3, encoding='utf-8').read()
if 'exitBox' not in s3:
    # 字段
    old = '''    /** 当前这一侧牌面的比例编码：0=6:4（默认） 1=5:4 2=4:3，左右各自独立 */
    private int ratio = 0;
    private Button ratioButton;'''
    new = old + '''

    /** 出口编号小牌（每侧独立）：编号文字（空 = 不显示）+ 位置 0=右上 1=左上 */
    private String exitCode = "";
    private int exitCorner = 0;
    private EditBox exitBox;
    private Button exitCornerButton;'''
    assert old in s3, 'PosterSelectScreen 字段锚点未匹配'
    s3 = s3.replace(old, new, 1)

    # 底部高度：从 96 加到 142，给出口输入行腾位置
    s3 = s3.replace('        return VISIBLE_ROWS * CELL + 96;', '        return VISIBLE_ROWS * CELL + 142;')
    s3 = s3.replace('        this.VISIBLE_ROWS = Math.max(2, (targetH - 96) / this.CELL);',
                    '        this.VISIBLE_ROWS = Math.max(2, (targetH - 142) / this.CELL);')

    # init：在 ratioButton addRenderableWidget 之后加出口控件
    old = '''        }).bounds(l + panelW() / 2 + 52, t + panelH() - 26, 84, 20).build();
        this.addRenderableWidget(this.ratioButton);

        refresh();'''
    new = '''        }).bounds(l + panelW() / 2 + 52, t + panelH() - 26, 84, 20).build();
        this.addRenderableWidget(this.ratioButton);

        // ---- 出口编号小牌：编号输入框 + 位置（右上/左上）按钮，编号空 = 不显示小牌 ----
        this.exitCode = readBeExitCode(this.side);
        this.exitCorner = readBeExitCorner(this.side);
        this.exitBox = new EditBox(this.font, l + 6, t + panelH() - 60, 130, 18,
                Component.literal("出口编号"));
        this.exitBox.setMaxLength(8);
        this.exitBox.setValue(this.exitCode);
        this.exitBox.setResponder(s -> {
            if (!s.equals(this.exitCode)) {
                this.exitCode = s;
                sendExitToServer();
            }
        });
        this.addRenderableWidget(this.exitBox);
        this.exitCornerButton = Button.builder(exitCornerLabel(), b -> {
            this.exitCorner = this.exitCorner == 0 ? 1 : 0;
            this.exitCornerButton.setMessage(exitCornerLabel());
            sendExitToServer();
        }).bounds(l + 140, t + panelH() - 62, 90, 20).build();
        this.addRenderableWidget(this.exitCornerButton);

        refresh();'''
    assert old in s3, 'init 出口锚点未匹配'
    s3 = s3.replace(old, new, 1)

    # 切侧时同步重读出口字段
    old = '''            // 左右牌面的比例各自独立：切侧后把该侧已存的比例读回来，比例按钮文字跟着刷新
            this.ratio = readBeRatio(this.side);
            if (this.ratioButton != null) this.ratioButton.setMessage(ratioLabel());'''
    new = old + '''
            // 出口编号小牌也每侧独立：切侧后重读该侧的编号/位置
            this.exitCode = readBeExitCode(this.side);
            this.exitCorner = readBeExitCorner(this.side);
            if (this.exitCornerButton != null) this.exitCornerButton.setMessage(exitCornerLabel());
            if (this.exitBox != null) this.exitBox.setValue(this.exitCode);'''
    assert old in s3, '侧切换锚点未匹配'
    s3 = s3.replace(old, new, 1)

    # 辅助方法：在 readBeRatio 后加
    old = '''    private int readBeRatio(int side) {'''
    idx = s3.index(old)
    end = s3.index('\n    }', idx) + len('\n    }')
    helpers = '''

    private Component exitCornerLabel() {
        return Component.literal(exitCorner == 1 ? "位置：左上" : "位置：右上");
    }

    private String readBeExitCode(int side) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null
                && mc.level.getBlockEntity(pos) instanceof com.hzy.lupai.block.SignBlockEntity sbe) {
            return sbe.getExitCode(side);
        }
        return "";
    }

    private int readBeExitCorner(int side) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null
                && mc.level.getBlockEntity(pos) instanceof com.hzy.lupai.block.SignBlockEntity sbe) {
            return sbe.getExitCorner(side);
        }
        return 0;
    }

    /** 把出口编号/位置发给服务端（编号空 = 关闭该侧小牌） */
    private void sendExitToServer() {
        if (onPick != null) return;
        com.hzy.lupai.net.PosterNet.CHANNEL.sendToServer(
                new com.hzy.lupai.net.PosterNet.SetExit(pos, side,
                        exitCode == null ? "" : exitCode.trim(), exitCorner));
    }'''
    s3 = s3[:end] + helpers + s3[end:]

    # 画提示/悬停名位置调整（腾出出口行）
    s3 = s3.replace('l + 6, t + ph - 40, 0x909090);', 'l + 6, t + ph - 84, 0x909090);')
    s3 = s3.replace('g.drawString(this.font, "§e" + e.label(), l + 6, t + ph - 52, 0xFFFF80);',
                    'g.drawString(this.font, "§e" + e.label(), l + 6, t + ph - 68, 0xFFFF80);')

    io.open(P3, 'w', encoding='utf-8').write(s3)
    print('PosterSelectScreen: 已加出口编号输入框 + 位置按钮')
else:
    print('PosterSelectScreen: 已有 exitBox，跳过或需要手工检查')

print('done (part 1)')
