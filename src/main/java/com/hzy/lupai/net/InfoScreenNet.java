package com.hzy.lupai.net;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.HighwayInfoScreenBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
  * 高速公路信息屏的网络包：退出编辑界面时，把「横杆长度 + 全部页文字 + 当前页 + 翻页动画 + 颜色」整份提交。
 */
public final class InfoScreenNet {

    private static final String PROTOCOL = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Lupai.MOD_ID, "infoscreen"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private InfoScreenNet() {
    }

    public static void register() {
        CHANNEL.messageBuilder(SaveAll.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SaveAll::encode).decoder(SaveAll::new)
                .consumerMainThread(SaveAll::handle).add();
    }

    /** 客户端 → 服务端：保存整块信息屏的配置 */
    public static final class SaveAll {
        final BlockPos pos;
        final int armLength;
        final int anim;
        final int color;
        final int currentPage;
        final List<String> pages;
        final CompoundTag nbt;

        public SaveAll(BlockPos pos, int armLength, int anim, int color, int currentPage, List<String> pages) {
            this.pos = pos;
            this.armLength = armLength;
            this.anim = anim;
            this.color = color;
            this.currentPage = currentPage;
            this.pages = pages == null ? new ArrayList<>() : new ArrayList<>(pages);
            CompoundTag tag = new CompoundTag();
            tag.putInt("ArmLength", armLength);
            tag.putInt("Anim", anim);
            tag.putInt("Color", color);
            tag.putInt("CurrentPage", currentPage);
            ListTag l = new ListTag();
            for (String s : this.pages) l.add(StringTag.valueOf(s == null ? "" : s));
            tag.put("Pages", l);
            this.nbt = tag;
        }

        static void encode(SaveAll m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeNbt(m.nbt);
        }

        SaveAll(FriendlyByteBuf buf) {
            this.pos = buf.readBlockPos();
            CompoundTag tag = buf.readNbt();
            if (tag == null) tag = new CompoundTag();
            this.nbt = tag;
            this.armLength = tag.getInt("ArmLength");
            this.anim = tag.getInt("Anim");
            this.color = tag.getInt("Color");
            this.currentPage = tag.getInt("CurrentPage");
            this.pages = new ArrayList<>();
            if (tag.contains("Pages", Tag.TAG_LIST)) {
                ListTag l = tag.getList("Pages", Tag.TAG_STRING);
                for (int i = 0; i < l.size(); i++) this.pages.add(l.getString(i));
            }
        }

        static void handle(SaveAll m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (!(sp.level().getBlockEntity(m.pos) instanceof HighwayInfoScreenBlockEntity sbe)) return;
                sbe.setArmLength(m.armLength);
        com.hzy.lupai.data.LastArm.record(sp.serverLevel(), com.hzy.lupai.data.LastArm.INFO, m.armLength);
                sbe.setAnim(m.anim);
                sbe.setColor(m.color);
                sbe.setPages(m.pages);
                sbe.setCurrentPage(m.currentPage);
                sbe.sync();
            });
            c.setPacketHandled(true);
        }
    }
}
