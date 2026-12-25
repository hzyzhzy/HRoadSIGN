package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.road.RoadSurfaces;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.Identifiers;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

@WailaPlugin
public final class RoadJadePlugin implements IWailaPlugin {
    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(OriginalBlockProvider.INSTANCE, com.hzy.lupai.road.RoadSurfaceBlock.class);
    }

    private enum OriginalBlockProvider implements IBlockComponentProvider {
        INSTANCE;
        private static final ResourceLocation UID = new ResourceLocation(Lupai.MOD_ID, "road_original_block");

        @Override public ResourceLocation getUid() { return UID; }
        @Override public int getDefaultPriority() { return 10000; }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            BlockState original = RoadSurfaces.originalState(accessor.getLevel(), accessor.getPosition());
            if (original == null || original.isAir() || original.getBlock() instanceof com.hzy.lupai.road.RoadSurfaceBlock) return;
            tooltip.clear();
            tooltip.add(original.getBlock().getName());
            for (Property<?> property : original.getProperties()) {
                tooltip.add(net.minecraft.network.chat.Component.literal(property.getName() + ": " + original.getValue((Property) property))
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        }
    }
}
