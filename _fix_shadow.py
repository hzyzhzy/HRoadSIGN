# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\render\ObjModel.java'
s = io.open(p, encoding='utf-8').read()

old = '''    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf) {'''
new = '''    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf) {
        render(pose, buf, alpha, light, texOf, false);
    }

    /**
     * @param cullBackface 是否做背面剔除。正常渲染要 false（手工画的圆柱/梯形板绕序不统一，
     *                     剔除会丢面）；但光影的<b>阴影渲染阶段</b>必须 true ——
     *                     牌面是双面片，两面在 shadow map 里深度几乎相同，
     *                     不剔除就会出现「牌面上罩一层自己影子」的斑纹。
     */
    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface) {'''
assert old in s
s = s.replace(old, new, 1)

old2 = '''            VertexConsumer vc = buf.getBuffer(
                    net.minecraft.client.renderer.RenderType.entityCutoutNoCull(tex));'''
new2 = '''            VertexConsumer vc = buf.getBuffer(cullBackface
                    ? net.minecraft.client.renderer.RenderType.entityCutout(tex)
                    : net.minecraft.client.renderer.RenderType.entityCutoutNoCull(tex));'''
assert old2 in s
s = s.replace(old2, new2, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('ObjModel ok')

# ---------------------------------------------------------------- SignRenderer: shadow pass 用单面
p2 = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignRenderer.java'
t = io.open(p2, encoding='utf-8').read()

old3 = '''        final boolean shadowPass = inShadowPass();
        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX
                        : (shadowPass ? null : panelLoc));'''
new3 = '''        // 阴影渲染阶段改用单面：牌面是双面片，两面在 shadow map 里深度几乎一样，
        // 不剔背面就会出现「牌面上罩一层自己的影子」。骨架照旧参与，地面影子还在。
        final boolean shadowPass = inShadowPass();
        model.render(pose, buf, 1.0f, light,
                mat -> (mat != null && mat.contains("metal")) ? METAL_TEX : panelLoc,
                shadowPass);'''
assert old3 in t
t = t.replace(old3, new3, 1)

io.open(p2, 'w', encoding='utf-8', newline='\n').write(t)
print('SignRenderer ok')
