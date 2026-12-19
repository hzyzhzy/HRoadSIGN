# -*- coding: utf-8 -*-
"""DecorRenderer：chevron 的 arrow 材质用新的箭头贴图。"""
import io

P = r'src\main\java\com\hzy\lupai\client\DecorRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'ARROW_TEX' not in s:
    anchor = '''    private static final Map<String, ObjModel> MODELS = new HashMap<>();'''
    add = '''    /** 诱导标正面牌面的箭头贴图（重画的 64x64 三重箭头） */
    private static final Map<String, String> ARROW_TEX = Map.ofEntries(
            Map.entry("chevron_bent_left", "arrow_left_green"),
            Map.entry("chevron_bent_right", "arrow_right_green"),
            Map.entry("chevron_straight_right", "arrow_right_green"),
            Map.entry("chevron_straight_left", "arrow_left_green"),
            Map.entry("chevron_bent_right_rev", "arrow_right_green"),
            Map.entry("chevron_straight_left_s", "arrow_left_gold"),
            Map.entry("chevron_straight_right_s", "arrow_right_gold"));
    private static final Map<String, ResourceLocation> ARROW_CACHE = new HashMap<>();

    private static ResourceLocation arrowTex(String id) {
        String n = ARROW_TEX.getOrDefault(id, "arrow_right_green");
        return ARROW_CACHE.computeIfAbsent(n, k ->
                new ResourceLocation(Lupai.MOD_ID, "textures/decor/" + k + ".png"));
    }

''' + anchor
    assert anchor in s
    s = s.replace(anchor, add, 1)

    old = '''        } else {
            m.render(pose, buf, 1.0f, light, mat -> tex(id));
        }
        pose.popPose();'''
    new = '''        } else {
            m.render(pose, buf, 1.0f, light, mat -> "arrow".equals(mat) ? arrowTex(id) : tex(id));
        }
        pose.popPose();'''
    assert old in s
    s = s.replace(old, new, 1)
    io.open(P, 'w', encoding='utf-8').write(s)
    print('DecorRenderer: arrow 贴图映射已加')
else:
    print('已改过')
