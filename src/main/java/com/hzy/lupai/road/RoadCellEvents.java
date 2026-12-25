package com.hzy.lupai.road;

import com.hzy.lupai.Lupai;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.TickEvent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 旧路面迁移不覆盖已挖空或替换的格子。 */
@Mod.EventBusSubscriber(modid = Lupai.MOD_ID)
public final class RoadCellEvents {
    private static final class Migration {
        long version = -1;
        Iterator<Map.Entry<BlockPos, BlockState>> it;
    }
    private static final Map<ServerLevel, Migration> PENDING = new WeakHashMap<>();

    private RoadCellEvents() {
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        long version = RoadStore.get(level).snapshot().version();
        Migration m = PENDING.get(level);
        if (m == null || m.version != version) {
            m = new Migration();
            m.version = version;
            m.it = RoadSurfaces.current(level).originals().entrySet().iterator();
            PENDING.put(level, m);
        }
        int budget = 64;
        while (budget-- > 0 && m.it.hasNext()) {
            var en = m.it.next();
            BlockPos pos = en.getKey();
            if (!level.isLoaded(pos)) continue;
            if (level.getBlockState(pos).getBlock() instanceof RoadSurfaceBlock)
                level.setBlock(pos, en.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        }
    }
}
