package com.hzy.lupai.net;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.GantryBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

/** 龙门架：编辑界面保存整份配置（臂长 + 每槽类型/尺寸/图片/出口编号）。 */
public final class GantryNet {
    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new net.minecraft.resources.ResourceLocation(Lupai.MOD_ID, "gantry"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private GantryNet() {
    }

    public static void register() {
        CHANNEL.messageBuilder(SaveAll.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SaveAll::encode).decoder(SaveAll::new)
                .consumerMainThread(SaveAll::handle).add();
    }

    public static final class SaveAll {
        final BlockPos pos;
        final CompoundTag nbt;

        public SaveAll(BlockPos pos, CompoundTag tag) {
            this.pos = pos;
            this.nbt = tag.copy();
        }

        static void encode(SaveAll m, FriendlyByteBuf buf) {
            buf.writeBlockPos(m.pos);
            buf.writeNbt(m.nbt);
        }

        SaveAll(FriendlyByteBuf buf) {
            pos = buf.readBlockPos();
            CompoundTag t = buf.readNbt();
            nbt = t == null ? new CompoundTag() : t;
        }

        static void handle(SaveAll m, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context c = ctx.get();
            ServerPlayer sp = c.getSender();
            c.enqueueWork(() -> {
                if (sp == null) return;
                if (sp.level().getBlockEntity(m.pos) instanceof GantryBlockEntity be) {
                    be.load(m.nbt);
                com.hzy.lupai.data.LastArm.record(sp.serverLevel(), com.hzy.lupai.data.LastArm.GANTRY, m.nbt.getInt("ArmLength"));
                    be.sync();
                }
            });
            c.setPacketHandled(true);
        }
    }
}
