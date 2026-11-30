package com.hzy.lupai.client;

import net.minecraft.client.gui.GuiGraphics;

/**
 * GUI 背景：深色磨砂。
 * <p>
 * ⚠ Minecraft 1.20.1 的 GUI 层<b>没有</b>原生高斯模糊（{@code renderBlurredBackground}
 * 是 1.21 才加的）。试过在 {@code Screen.render} 里手挂原版 {@code shaders/post/blur.json}
 * 后期链：模糊出来了，但它把 GUI 的绘制整个吞掉，界面元素一个都画不出来。
 * 又试过噪声纹理平铺，同样会和 GUI 批次打架。
 * <p>
 * 所以只用最稳的两次 fill/fillGradient：深色底 + 顶部一点反光，
 * 面板自己带边框和渐变，整体就是磨砂玻璃的观感。
 */
public final class GuiBlur {

    private GuiBlur() {
    }

    public static void apply(GuiGraphics g, int width, int height) {
        // 深色底（压住游戏画面）
        g.fill(0, 0, width, height, 0xD00B0D12);
        // 顶部一点冷色反光，做出玻璃质感
        g.fillGradient(0, 0, width, height / 3, 0x22C8D8FF, 0x00FFFFFF);
        // 底部一点深色压边
        g.fillGradient(0, height - height / 4, width, height, 0x00FFFFFF, 0x44000000);
    }
}
