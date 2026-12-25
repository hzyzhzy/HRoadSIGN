package com.hzy.lupai.road;

/** 修路区域对世界方块的处理方式；旧存档缺字段按全部替换。 */
public enum RoadReplaceMode {
    ALL("替换全部（空气+方块）"),
    BLOCKS_ONLY("仅替换方块"),
    NONE("完全不替换");

    public final String label;

    RoadReplaceMode(String label) { this.label = label; }

    public RoadReplaceMode next() { return values()[(ordinal() + 1) % values().length]; }

    public static RoadReplaceMode parse(String name) {
        if (name != null) for (var m : values()) if (m.name().equals(name)) return m;
        return ALL;
    }
}
