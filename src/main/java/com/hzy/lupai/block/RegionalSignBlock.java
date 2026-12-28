package com.hzy.lupai.block;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

public final class RegionalSignBlock extends SignBlock {
    public enum Style {
        JP("jp", 1, 0.986f, 2.35f, 1.81f, .483f, 0x15549e),
        HK("hk", 2, 0, 2.26f, 1.94f, .451f, 0xf3f3ee),
        US("us", 3, 0, 2.43f, 1.93f, .370f, 0x00694e),
        SH("sh", 4, 0, 2.11f, 1.76f, .459f, 0xe9e3c9);
        public final String id;
        public final int code, rgb;
        public final float x, y, width, height;
        Style(String key, int code, float x, float y, float width, float height, int rgb) {
            this.id = "sign_small_" + key;
            this.code = code;
            this.x = x; this.y = y; this.width = width; this.height = height; this.rgb = rgb;
        }
        public static Style fromCode(int n) {
            return switch (n) { case 1 -> JP; case 2 -> HK; case 3 -> US; case 4 -> SH; default -> null; };
        }
    }
    public final Style style;
    public RegionalSignBlock(Style style) {
        super(Properties.of().mapColor(MapColor.METAL).strength(1.5f).noOcclusion().dynamicShape(), Kind.SMALL);
        this.style = style;
    }
    public static Style style(BlockState state) {
        return state.getBlock() instanceof RegionalSignBlock b ? b.style : null;
    }
}
