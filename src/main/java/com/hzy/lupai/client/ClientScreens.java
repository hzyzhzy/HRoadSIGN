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

    /** 道路标牌方块：上下双槽路牌扳手编辑界面 */
    public static void openRoadSignEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new RoadSignEditScreen(pos));
    }

    public static void openCopperTextEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new CopperTextEditScreen(pos));
    }

    /** 交通信号杆的横杆编辑（手持扳手、非潜行右击） */
    public static void openArmEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new ArmEditScreen(pos));
    }

    /** 高速公路信息屏的编辑界面（横杆长度 / 页文字 / 翻页动画 / 颜色） */
    public static void openInfoScreenEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new InfoScreenEditScreen(pos));
    }

    /** 线形诱导标的旋转角度调节（手持扳手右击） */
    public static void openChevronEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new ChevronAngleEditScreen(pos));
    }

    /** 龙门架编辑界面（手持扳手右击） */
    public static void openGantryEdit(BlockPos pos) {
        Minecraft.getInstance().setScreen(new GantryEditScreen(pos));
    }
}
