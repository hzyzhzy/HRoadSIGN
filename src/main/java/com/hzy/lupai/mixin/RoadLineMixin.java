package com.hzy.lupai.mixin;

import com.hzy.lupai.client.road.RoadAttachmentView;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;

@Pseudo
@Mixin(targets="nl.requios.effortlessbuilding.buildmode.buildmodes.Line", remap=false)
public abstract class RoadLineMixin {
    @Unique private BlockPos lupai$start, lupai$end;
    @Inject(method="findSecondPos",at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void lupai$endpoint(Player player, BlockPos first, boolean preview, CallbackInfoReturnable<BlockPos> ci) {
        lupai$start = lupai$end = null;
        var level=player.level();
        var support=com.hzy.lupai.road.RoadGeometry.support(level,first);
        if(support==null && com.hzy.lupai.road.RoadGeometry.target(level,first)==null) return;
        BlockHitResult hit=Minecraft.getInstance().hitResult instanceof BlockHitResult h ? h : null;
        if(hit==null || hit.getType()!=HitResult.Type.BLOCK) hit=com.hzy.lupai.client.road.RoadAttachmentView.farHit(player);
        List<BlockPos> path=null;
        if(hit!=null && hit.getType()==HitResult.Type.BLOCK) {
            var end=hit.getBlockPos();
            var top=com.hzy.lupai.road.RoadGeometry.target(level,end);
            if(support!=null && top!=null) end=top;
            path=RoadAttachmentView.line(first,end);
        }
        if(path==null || path.isEmpty()) path=List.of(first);
        lupai$start = first.immutable();
        lupai$end = path.get(path.size()-1);
        ci.setReturnValue(lupai$end);
    }
    @Inject(method="getAllBlocks",at=@At("HEAD"),cancellable=true,require=0,remap=false)
    private void lupai$line(Player player,int x,int y,int z,int u,int v,int w,CallbackInfoReturnable<List<BlockPos>> ci) {
        if (lupai$start == null || !lupai$start.equals(new BlockPos(x,y,z))) return;
        var path = RoadAttachmentView.line(lupai$start,lupai$end);
        if (path == null) { ci.setReturnValue(List.of()); return; }
        int nx=Math.abs(u-x), ny=Math.abs(v-y), nz=Math.abs(w-z);
        if (!lupai$end.equals(new BlockPos(u,v,w))) {
            int max=Math.max(nx,Math.max(ny,nz));
            int n=0;
            for (var p:path) {
                if (Math.abs(p.getX()-x)>max || Math.abs(p.getY()-y)>max || Math.abs(p.getZ()-z)>max) break;
                n++;
            }
            path=path.subList(0,n);
        }
        ci.setReturnValue(path);
    }
}
