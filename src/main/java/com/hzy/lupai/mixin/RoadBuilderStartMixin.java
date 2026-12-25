package com.hzy.lupai.mixin;

import com.hzy.lupai.road.RoadGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets="nl.requios.effortlessbuilding.systems.BuilderChain",remap=false)
public abstract class RoadBuilderStartMixin {
    @Redirect(method="findStartPosition",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;m_121945_(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;",remap=false),require=0,remap=false)
    private BlockPos lupai$production(BlockPos base,Direction face) {
        return lupai$slot(base,face);
    }
    @Redirect(method="findStartPosition",at=@At(value="INVOKE",target="Lnet/minecraft/core/BlockPos;relative(Lnet/minecraft/core/Direction;)Lnet/minecraft/core/BlockPos;",remap=false),require=0,remap=false)
    private BlockPos lupai$start(BlockPos base,Direction face) {
        return lupai$slot(base,face);
    }
    @Unique private static BlockPos lupai$slot(BlockPos base,Direction face) {
        var world=Minecraft.getInstance().level;
        var slot=world!=null && face==Direction.UP?RoadGeometry.target(world,base):null;
        return slot!=null?slot:base.relative(face);
    }
}
