package com.hzy.lupai.client;

import com.hzy.lupai.Lupai;
import com.hzy.lupai.block.CityLampBlockEntity;
import com.hzy.lupai.block.SignBlock;
import com.hzy.lupai.block.SignBlockEntity;
import com.hzy.lupai.block.FestivalPoleBlockEntity;
import com.hzy.lupai.block.RoadSignBlockEntity;
import com.hzy.lupai.block.CopperTextBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Method;
import java.util.function.Function;

/**
  * 与 IVR（IVR-1.2-pre-release-r13）的兼容层。
  * <p>
  * 它干了什么：net.hulan.ivr.mixin.BlockEntityRenderOptimizeMixin 给所有
  * 方块实体加了一层自定义的视锥 / 遮挡剔除，判定用的包围球半径是写死的
  * BlockEntityVisibility.classify(be, 8.0) —— 也就是按 8 格估。
  * <p>
  * 为什么路牌会中招：大牌模型 13.5 × 3、离地 8 格，实际包围盒远大于 8 格。
  * 只要它不在视角正中，就被判成 VIEW_CULLED / OCCLUDED，
  * 直接 CallbackInfo.cancel() 掉整个渲染 —— 表现就是
  * 「路牌 / NTE 装饰 / 箱子在视距边缘之前就消失，站得越偏越早没」。
  * <p>
  * 怎么绕过去：IVR 提供了公开的
  * BlockEntityVisibility.registerBoundsProvider(Class, Function<BE, AABB>)，
  * 注册过的类会改用我们返回的真实包围盒（内部注册时还会清空它自己的缓存）。
  * 这里用反射注册，没装 IVR 就静默跳过，不产生硬依赖。
 */
public final class IvrCompat {

    private IvrCompat() {
    }

    /** 客户端初始化时调一次；IVR 不在就什么都不做 */
    public static void install() {
        try {
            Class<?> cls = Class.forName("net.hulan.ivr.utils.BlockEntityVisibility");
            Method m = cls.getMethod("registerBoundsProvider", Class.class, Function.class);
            Function<SignBlockEntity, AABB> fn = IvrCompat::bounds;
            m.invoke(null, SignBlockEntity.class, fn);
            Function<FestivalPoleBlockEntity, AABB> fn2 = FestivalPoleBlockEntity::getRenderBoundingBox;
            m.invoke(null, FestivalPoleBlockEntity.class, fn2);
            Function<CityLampBlockEntity, AABB> fn3 = CityLampBlockEntity::getRenderBoundingBox;
            m.invoke(null, CityLampBlockEntity.class, fn3);
            Function<RoadSignBlockEntity, AABB> fn4 = RoadSignBlockEntity::getRenderBoundingBox;
            m.invoke(null, RoadSignBlockEntity.class, fn4);
            Function<CopperTextBlockEntity, AABB> fn5 = CopperTextBlockEntity::getRenderBoundingBox;
            m.invoke(null, CopperTextBlockEntity.class, fn5);
            Lupai.LOG.info("[lupai] 已向 IVR 注册路牌、道路标牌、铜字与灯具真实包围盒（避开它 8 格估算的误剔除）");
        } catch (ClassNotFoundException e) {
            // 没装 IVR，本来就不需要这个兼容层
        } catch (Throwable t) {
            Lupai.LOG.warn("[lupai] 注册 IVR 包围盒失败（不影响正常渲染）", t);
        }
    }

    /**
      * 路牌的真实包围盒。
      * 大牌：水平 ±7、竖直 -1 ~ +12（模型 13.5 宽、牌面到 y+11）；
      * 小牌：水平 ±2、竖直 -1 ~ +4。按任意朝向旋转都能包住。
     */
    private static AABB bounds(SignBlockEntity be) {
        BlockPos p = be.getBlockPos();
        boolean big = be.getBlockState().getBlock() instanceof SignBlock sb
                && sb.kind() != SignBlock.Kind.SMALL;
        if (big || be.getBlockState().getBlock() instanceof com.hzy.lupai.block.RegionalSignBlock) {
            return be.getRenderBoundingBox();
        }
        return new AABB(p.getX() - 2.0, p.getY() - 1.0, p.getZ() - 2.0,
                p.getX() + 3.0, p.getY() + 4.0, p.getZ() + 3.0);
    }
}
