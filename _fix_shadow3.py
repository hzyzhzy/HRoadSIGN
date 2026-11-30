# -*- coding: utf-8 -*-
import io

# ---------------------------------------------------------------- ObjModel: 按材质 z 偏移
p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\render\ObjModel.java'
s = io.open(p, encoding='utf-8').read()

old = '''    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();'''
new = '''    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface) {
        render(pose, buf, alpha, light, texOf, cullBackface, null);
    }

    /**
     * @param zBias 按材质给的局部 z 偏移（model 局部坐标，正 = 往牌面前方）。
     *              shadow 阶段把骨架往后推一点，避免它把自己的影子打到牌面上。
     */
    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface,
                       java.util.function.ToDoubleFunction<String> zBias) {
        PoseStack.Pose p = pose.last();
        Matrix4f mat = p.pose();
        Matrix3f nmat = p.normal();'''
assert old in s
s = s.replace(old, new, 1)

# 组循环里按材质偏移：找到 "for (Group g : groups) {" 之后到 texOf.apply 之前
old2 = '''        for (Group g : groups) {
            if (g.faces.isEmpty()) continue;
            net.minecraft.resources.ResourceLocation tex = texOf.apply(g.material);
            if (tex == null) continue;'''
new2 = '''        for (Group g : groups) {
            if (g.faces.isEmpty()) continue;
            net.minecraft.resources.ResourceLocation tex = texOf.apply(g.material);
            if (tex == null) continue;
            double dz = (zBias == null) ? 0.0 : zBias.applyAsDouble(g.material);
            if (dz != 0.0) {
                pose.pushPose();
                pose.translate(0.0, 0.0, dz);
                p = pose.last();
                mat = p.pose();
                nmat = p.normal();
            }'''
assert old2 in s
s = s.replace(old2, new2, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('ObjModel zBias ok')

# ---------------------------------------------------------------- SignRenderer: 恢复渲染 + 单面 + 骨架偏移
p2 = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignRenderer.java'
t = io.open(p2, encoding='utf-8').read()

old3 = '''        // 光影的阴影渲染阶段直接跳过整块牌：
        //   牌面是 6×4 格的双面大平面，横梁又贴在牌面背后 0.1 格 —— 两者在 shadow map 里
        //   深度几乎相同，牌面就会收到「横梁 + 自己」的影子，表现就是靠近时牌面上一块怪影子、
        //   走远（超出阴影覆盖范围）就没了。单面渲染只能解决自遮挡，挡不住横梁投上来，
        //   所以整块牌不参与阴影投射。代价：地面上不再有牌子自己的影子。
        if (inShadowPass()) return;

        final ResourceLocation panelLoc = loc;'''
new3 = '''        final ResourceLocation panelLoc = loc;'''
assert old3 in t
t = t.replace(old3, new3, 1)

old4 = '''        // m_metal 用金属灰贴图（大小牌都一样，小牌的柱/抱箍/底座已拆成 m_metal）；
        // m_panel 用动态绘制的牌面。
        // light 用真实世界光照（不要 FULL_BRIGHT，否则阴天/夜里也发亮）
        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX : panelLoc);'''
new4 = '''        // m_metal 用金属灰贴图（大小牌都一样，小牌的柱/抱箍/底座已拆成 m_metal）；
        // m_panel 用动态绘制的牌面。
        // light 用真实世界光照（不要 FULL_BRIGHT，否则阴天/夜里也发亮）
        //
        // 光影的阴影阶段：牌面改成单面渲染（双面片在 shadow map 里两面深度几乎一样，
        // 会自己遮自己，表现为牌面上一层怪影子）；骨架往后推 0.5 格，
        // 免得它的深度和牌面打架、把影子打到牌面正面。地面上的牌子影子照旧有。
        final boolean shadowPass = inShadowPass();
        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX : panelLoc,
                shadowPass,
                shadowPass ? (mat -> (mat != null && mat.contains("metal")) ? -0.5 : 0.0) : null);'''
assert old4 in t
t = t.replace(old4, new4, 1)

io.open(p2, 'w', encoding='utf-8', newline='\n').write(t)
print('SignRenderer ok')
