# -*- coding: utf-8 -*-
"""修两件事：
1) 字反了：上一版用 rotateX(180) 是纯旋转，正面转到背面去了 -> 看到镜像的背面。
   回到负 Y 缩放（显示正确），法线问题用「固定法线」在 ObjModel 里解决。
2) 模型挡住下面按钮：给 3D 预览加 scissor 裁剪，模型出不了预览区。"""
import io

ROOT = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai'

# ---------------------------------------------------------------- 1) ObjModel：支持固定法线
p = ROOT + r'\render\ObjModel.java'
s = io.open(p, encoding='utf-8').read()

old = '''    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface) {
        render(pose, buf, alpha, light, texOf, cullBackface, null);
    }'''
new = '''    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface) {
        render(pose, buf, alpha, light, texOf, cullBackface, null, false);
    }

    /**
     * @param fixedNormal true = 所有顶点用同一个朝前法线。
     *                    GUI 里为了把 Y 朝上的模型塞进 Y 朝下的界面，必须做 Y 镜像，
     *                    镜像会让法线朝里、光照随旋转闪；固定法线就没有这个问题。
     */
    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface,
                       java.util.function.ToDoubleFunction<String> zBias,
                       boolean fixedNormal) {'''
assert old in s
s = s.replace(old, new, 1)

# 原签名里多一个 zBias 参数的重载要转调新的
old2 = '''    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface,
                       java.util.function.ToDoubleFunction<String> zBias) {
        PoseStack.Pose p = pose.last();'''
new2 = '''    public void render(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                       float alpha, int light,
                       java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                       boolean cullBackface,
                       java.util.function.ToDoubleFunction<String> zBias) {
        render(pose, buf, alpha, light, texOf, cullBackface, zBias, false);
    }

    private void renderBody(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buf,
                            float alpha, int light,
                            java.util.function.Function<String, net.minecraft.resources.ResourceLocation> texOf,
                            boolean cullBackface,
                            java.util.function.ToDoubleFunction<String> zBias,
                            boolean fixedNormal) {
        PoseStack.Pose p = pose.last();'''
assert old2 in s
s = s.replace(old2, new2, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('ObjModel 签名改造 ok')
