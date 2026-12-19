# -*- coding: utf-8 -*-
"""SignRenderer：海报牌用 poster.obj；右侧牌面 m_panel_r 用自己的贴图。"""
import io, sys

P = r'src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'posterModel' in s:
    print('已改过'); sys.exit(0)

# 1) 模型字段 + 加载
old = '''    private static ObjModel smallModel;
    private static ObjModel bigModel;
    private static boolean modelsTried;'''
new = '''    private static ObjModel smallModel;
    private static ObjModel bigModel;
    /** 海报牌专用模型：整块牌外移 + 另一侧镜像一份（tools/gen_poster_obj.py 生成） */
    private static ObjModel posterModel;
    private static boolean modelsTried;'''
assert old in s
s = s.replace(old, new, 1)

old = '''        smallModel = loadObj("/assets/lupai/models/sign/small.obj");
        bigModel = loadObj("/assets/lupai/models/sign/big.obj");'''
new = '''        smallModel = loadObj("/assets/lupai/models/sign/small.obj");
        bigModel = loadObj("/assets/lupai/models/sign/big.obj");
        posterModel = loadObj("/assets/lupai/models/sign/poster.obj");'''
assert old in s
s = s.replace(old, new, 1)

# 2) 选模型：POSTER -> posterModel
old = '''        boolean big = state.getBlock() instanceof SignBlock sb
                && (sb.kind() == SignBlock.Kind.BIG || sb.kind() == SignBlock.Kind.POSTER);
        ObjModel model = big ? bigModel : smallModel;'''
new = '''        boolean posterKind = state.getBlock() instanceof SignBlock sbp
                && sbp.kind() == SignBlock.Kind.POSTER;
        boolean big = state.getBlock() instanceof SignBlock sb
                && (sb.kind() == SignBlock.Kind.BIG || sb.kind() == SignBlock.Kind.POSTER);
        // 海报牌用 poster.obj（双面：左右各一块牌），普通大牌仍用 big.obj
        ObjModel model = posterKind ? (posterModel != null ? posterModel : bigModel)
                : (big ? bigModel : smallModel);'''
assert old in s
s = s.replace(old, new, 1)

# 3) sig 加右侧图
old = '                + "|p" + be.getPosterIndex() + "|" + be.getPosterName()'
new = '                + "|p" + be.getPosterIndex() + "|" + be.getPosterName()\n                + "|p2" + be.getPosterIndex2() + "|" + be.getPosterName2()'
assert old in s
s = s.replace(old, new, 1)

# 4) 右侧贴图：在 panelLoc 之前算
old = '''        final ResourceLocation panelLoc = loc;
        pose.pushPose();'''
new = '''        final ResourceLocation panelLoc = loc;
        // 海报牌右侧牌面（m_panel_r）的贴图：没选图就回退成左图
        ResourceLocation locR = null;
        if (posterKind) {
            try {
                BufferedImage texR = SignDataProvider.bigTexture(be, theme, 1);
                if (texR != null) locR = upload(sig + "|R", texR);
            } catch (Throwable t) {
                Lupai.LOG.warn("海报右侧贴图失败: {}", t.toString());
            }
        }
        final ResourceLocation panelLocR = (locR != null) ? locR : panelLoc;
        pose.pushPose();'''
assert old in s
s = s.replace(old, new, 1)

# 5) 材质映射
old = '''        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX : panelLoc);'''
new = '''        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX
                        : ((mat != null && mat.contains("panel_r")) ? panelLocR : panelLoc));'''
assert old in s
s = s.replace(old, new, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('SignRenderer 已改：posterModel + m_panel_r 贴图')
