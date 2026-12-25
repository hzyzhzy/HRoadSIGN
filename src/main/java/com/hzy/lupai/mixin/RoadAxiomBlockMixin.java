package com.hzy.lupai.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.server.level.ServerLevel;
import com.hzy.lupai.road.RoadAttachments;

@Pseudo
@Mixin(targets="com.moulberry.axiom.packets.AxiomServerboundSetBlock",remap=false)
public abstract class RoadAxiomBlockMixin {
    @Inject(method="setWithoutUpdates",at=@At("RETURN"),require=0,remap=false)
    private static void lupai$changed(ServerLevel level, net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state, CallbackInfo ci) {
        RoadAttachments.changed(level,pos);
    }
}
