package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.CityLampSpec;
import com.hzy.lupai.block.ModBlocks;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 装饰方块的 block/decor 占位模型只为粒子提供贴图。Voxy 不识别 ENTITYBLOCK_ANIMATED，
 * 会把这些占位立方体和缺失贴图一起烘焙进远景；清空 baked quads 后由 DecorRenderer 绘制真实 OBJ。
 */
public final class DecorBakedModelGuard {
    private static final String DECOR_PREFIX = "block/decor/";

    private DecorBakedModelGuard() {}

    public static void register(IEventBus bus) {
        bus.addListener(DecorBakedModelGuard::onModifyBakingResult);
    }

    public static void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        int replaced = 0, lupai = 0;
        StringBuilder sample = new StringBuilder();
        for (Map.Entry<ResourceLocation, BakedModel> entry : event.getModels().entrySet()) {
            ResourceLocation id = entry.getKey();
            if (!Lupai.MOD_ID.equals(id.getNamespace())) continue;
            lupai++;
            // Forge 的物品模型同样以裸方块/物品名作 ModelResourceLocation，variant=inventory；
            // 它们不是 Voxy 烘焙的方块占位模型，绝不能清空，否则装饰物品栏图标全部消失。
            if (id instanceof ModelResourceLocation mrl && "inventory".equals(mrl.getVariant())) continue;
            if (!isDecorPath(id.getPath())) {
                if (sample.length() < 160) sample.append(sample.length() == 0 ? "" : ", ").append(id.getPath());
                continue;
            }
            BakedModel original = entry.getValue();
            if (original == null) continue;
            entry.setValue(new EmptyDecorBakedModel(original.getParticleIcon()));
            replaced++;
        }
        Lupai.LOG.info("[lupai] 装饰方块占位 baked 模型：lupai共 {} 个，已清空 {} 个；样例键 {}",
                lupai, replaced, sample);
    }

    private static boolean isDecorPath(String path) {
        if (path.startsWith(DECOR_PREFIX) || path.startsWith("decor/")) return true;
        if (path.startsWith("block/")) path = path.substring(6);
        if (CityLampSpec.isLamp(path)) return true;
        for (String id : ModBlocks.DECOR_IDS) {
            if (path.equals(id)) return true;
        }
        return false;
    }

    private static final class EmptyDecorBakedModel implements BakedModel {
        private final TextureAtlasSprite particle;

        private EmptyDecorBakedModel(TextureAtlasSprite particle) {
            this.particle = particle;
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random) {
            return Collections.emptyList();
        }

        @Override
        public boolean useAmbientOcclusion() {
            return false;
        }

        @Override
        public boolean isGui3d() {
            return false;
        }

        @Override
        public boolean usesBlockLight() {
            return false;
        }

        @Override
        public boolean isCustomRenderer() {
            return false;
        }

        @Override
        public TextureAtlasSprite getParticleIcon() {
            return particle;
        }

        @Override
        public ItemOverrides getOverrides() {
            return ItemOverrides.EMPTY;
        }
    }
}
