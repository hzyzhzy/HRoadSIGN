package com.hzy.lupai.net;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.TrafficLightBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

/**
  * 交通信号杆的网络包。
  * <p>
  * 只发一条：退出编辑界面时整份状态一起提交。
  * <p>
  * 以前是「点一次 + 发一个长度包、点一次格子发一个槽位包」，结果出现
  * 「退出再进槽位还在（那是客户端内存里的），一点增长横杆就被服务端数据覆盖回空」
  * —— 逐个操作发包在任何一条丢失时都会写下半截状态。现在改成：界面上所有操作只改本地，
  * 退出时把「长度 + 全部槽位 + 镜头位姿」一次性交给服务端，写进去再统一同步回来。
 */
public final class ArmNet {

    private static final String PROTOCOL = "2";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Lupai.MOD_ID, "arm"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private ArmNet() {
    }

    public static void register() {
        CHANNEL.messageBuilder(SaveAll.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SaveAll::encode).decoder(SaveAll::new)
                .consumerMainThread(SaveAll::handle).add();
        CHANNEL.messageBuilder(SetRoadName.class, 1, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetRoadName::encode).decoder(SetRoadName::new)
                .consumerMainThread(SetRoadName::handle).add();
    }

    /**
      * 客户端 → 服务端：设置灯杆路名牌的文字。
      * <p>
      * 路名和字体一样要落在方块实体里再广播，否则只有编辑的人自己看得到，
      * 别的玩家挂同一根杆看到的是空白。
     */
    public static final class SetRoadName {
        final BlockPos pos;
        final String cn, en;
        /** 自定义方向图（海报库文件名），空 = 自动箭头/彩蛋 */
        final String dirImage;
        final int slot;

        public SetRoadName(BlockPos pos, String cn, String en) {
            this(pos, cn, en, "");
        }

        public SetRoadName(BlockPos pos, String cn, String en, String dirImage) {
            this(pos, cn, en, dirImage, -1);
        }

        public SetRoadName(BlockPos pos, String cn, String en, String dirImage, int slot) {
            this.pos = pos;
            this.cn = cn == null ? "" : cn;
            this.en = en == null ? "" : en;
            this.dirImage = dirImage == null ? "" : dirImage;
            this.slot = slot;
        }

        static void encode(SetRoadName m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeUtf(m.cn, 128);
            buf.writeUtf(m.en, 128);
            buf.writeUtf(m.dirImage, 200);
            buf.writeVarInt(m.slot);
        }

        SetRoadName(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.cn = buf.readUtf(128);
            this.en = buf.readUtf(128);
            this.dirImage = buf.readUtf(200);
            this.slot = buf.readVarInt();
        }

        static void handle(SetRoadName m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof TrafficLightBlockEntity tbe)) return;
                tbe.setRoadCn(m.cn);
                tbe.setRoadEn(m.en);
                tbe.setDirImage(m.dirImage);
                if (m.slot >= 0) {
                    if (tbe.getArmLength() <= m.slot) tbe.setArmLength(m.slot + 1);
                    tbe.setSlot(m.slot, TrafficLightBlockEntity.SLOT_ROADNAME);
                }
                // 有内容 = 玩家手动填的（复制工具会跟着搬）；两个都空 = 交回自动（到新位置重算）
                tbe.setRoadManual(!(m.cn.isEmpty() && m.en.isEmpty()));
                tbe.sync();
                Lupai.LOG.info("路名牌已设置 pos={} '{}' / '{}' 方向图='{}'",
                        m.pos, m.cn, m.en, m.dirImage);
            });
            c.setPacketHandled(true);
        }
    }

    /** 客户端 → 服务端：横杆长度 + 每格挂件 + 灯箱横放开关 + 预览镜头位姿，一次写全 */
    public static final class SaveAll {
        final BlockPos pos;
        final int length;
        final int[] slots;
        /** 灯箱是否横放（整根杆一起） */
        final boolean horizontal;
        final float camX, camY, camZ, camYaw, camPitch;
        /** 每槽标志牌图标下标（-1=未选/默认），随 SaveAll 一起提交 */
        int[] roundIcons = new int[0];

        public SaveAll(BlockPos pos, int length, int[] slots, boolean horizontal,
                       double camX, double camY, double camZ, float camYaw, float camPitch) {
            this.pos = pos;
            this.length = length;
            this.slots = slots == null ? new int[0] : slots;
            this.horizontal = horizontal;
            this.camX = (float) camX;
            this.camY = (float) camY;
            this.camZ = (float) camZ;
            this.camYaw = camYaw;
            this.camPitch = camPitch;
        }

        public SaveAll setRoundIcons(int[] arr) { this.roundIcons = arr == null ? new int[0] : arr; return this; }

        static void encode(SaveAll m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeVarInt(m.length);
            buf.writeVarInt(m.slots.length);
            for (int s : m.slots) buf.writeVarInt(s);
        buf.writeVarInt(m.roundIcons.length);
        for (int s : m.roundIcons) buf.writeVarInt(s);
            buf.writeBoolean(m.horizontal);
            buf.writeFloat(m.camX);
            buf.writeFloat(m.camY);
            buf.writeFloat(m.camZ);
            buf.writeFloat(m.camYaw);
            buf.writeFloat(m.camPitch);
        }

        SaveAll(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            this.length = buf.readVarInt();
            int n = buf.readVarInt();
            this.slots = new int[n];
            for (int i = 0; i < n; i++) slots[i] = buf.readVarInt();
        int rn = buf.readVarInt();
        this.roundIcons = new int[rn];
        for (int i = 0; i < rn; i++) roundIcons[i] = buf.readVarInt();
            this.horizontal = buf.readBoolean();
            this.camX = buf.readFloat();
            this.camY = buf.readFloat();
            this.camZ = buf.readFloat();
            this.camYaw = buf.readFloat();
            this.camPitch = buf.readFloat();
        }

        static void handle(SaveAll m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos)
                        instanceof TrafficLightBlockEntity tbe)) {
                    Lupai.LOG.warn("[lupai] SaveAll 找不到方块实体 pos={}", m.pos);
                    return;
                }
                tbe.setArmLength(m.length);
        com.hzy.lupai.data.LastArm.record(sp.serverLevel(), com.hzy.lupai.data.LastArm.TRAFFIC, m.length);
                for (int i = 0; i < m.slots.length; i++) {
                    tbe.setSlot(i, m.slots[i]);
                }
                tbe.setHorizontal(m.horizontal);
        for (int i = 0; i < m.roundIcons.length; i++) tbe.setSlotRoundIcon(i, m.roundIcons[i]);
                tbe.setPreviewCam(m.camX, m.camY, m.camZ, m.camYaw, m.camPitch);
                tbe.sync();
                Lupai.LOG.info("[lupai] 已保存信号杆 pos={} 长度={} 挂件={} 横放={}",
                        m.pos, tbe.getArmLength(), java.util.Arrays.toString(m.slots),
                        tbe.isHorizontal());
            });
            c.setPacketHandled(true);
        }
    }
}
