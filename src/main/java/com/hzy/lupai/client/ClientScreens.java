package com.hzy.lupai.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** 打开客户端界面（从公共代码里调，避免服务端加载客户端类） */
public final class ClientScreens {

    private ClientScreens() {
    }

    public static void openPoster(BlockPos pos) {
        Minecraft.getInstance().setScreen(new PosterSelectScreen(pos));
    }

    public static void openSignEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new SignEditScreen(pos));
    }
}
