package com.hzy.lupai.mixin;

import com.hzy.lupai.client.road.RoadSurfaceRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets="net.irisshaders.iris.shadows.ShadowRenderer",remap=false)
public abstract class RoadShadowMixin {
    @Shadow(remap=false) public static Frustum FRUSTUM;
    @Shadow(remap=false) public static org.joml.Matrix4f MODELVIEW;
    @Inject(method="copyPreTranslucentDepth",at=@At("HEAD"),require=0,remap=false)
    private void lupai$cast(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if(FRUSTUM==null || MODELVIEW==null) return;
        var mc=net.minecraft.client.Minecraft.getInstance();
        var stack=new PoseStack();
        stack.last().pose().set(MODELVIEW);
        MODELVIEW.normal(stack.last().normal());
        RoadSurfaceRenderer.shadow(stack,mc.renderBuffers().bufferSource(),mc.gameRenderer.getMainCamera().getPosition(),FRUSTUM);
    }
}
