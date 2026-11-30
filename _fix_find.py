# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\block\SignBlock.java'
s = io.open(p, encoding='utf-8').read()

start = s.index('    /**\n     * 找玩家视线里最近的一块海报牌')
end = s.index('    public static void cyclePosterBackward')
old = s[start:end]

new = '''    /**
     * 找玩家视线真正穿过的最近一块海报牌。
     * <p>
     * 牌面比方块本身高得多（模型 11 格高），手持工具对着牌面右击时射线打在空气上，
     * 所以这里用「牌面高度区间的包围盒」自己打一条射线 —— 单看点积太容易漏
     * （站在牌子前抬头，到牌面中心的点积往往只有 0.9）。
     */
    public static SignBlockEntity findNearbyPoster(Level level, Player player, int radius) {
        if (level == null || player == null) return null;
        var eye = player.getEyePosition(1.0f);
        var look = player.getViewVector(1.0f);
        var end = eye.add(look.scale(radius));
        BlockPos base = player.blockPosition();
        SignBlockEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-radius, -radius, -radius),
                base.offset(radius, radius, radius))) {
            BlockState st = level.getBlockState(p);
            if (!(st.getBlock() instanceof SignBlock sb) || sb.kind() != Kind.POSTER) continue;
            if (!(level.getBlockEntity(p) instanceof SignBlockEntity sbe)) continue;
            // 牌面大致在方块上方 5~11 格、水平 ±4 格的范围
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(
                    p.getX() - 4.0, p.getY() + 5.0, p.getZ() - 4.0,
                    p.getX() + 5.0, p.getY() + 11.0, p.getZ() + 5.0);
            var hit = box.clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceToSqr(eye);
            if (d < bestDist) {
                bestDist = d;
                best = sbe;
            }
        }
        return best;
    }

'''
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('findNearbyPoster rewritten')

q = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\item\SignWrenchItem.java'
t = io.open(q, encoding='utf-8').read()
t = t.replace('SignBlock.findNearbyPoster(level, player, 24, 0.97)',
              'SignBlock.findNearbyPoster(level, player, 24)')
io.open(q, 'w', encoding='utf-8', newline='\n').write(t)
print('wrench call updated:', 'findNearbyPoster(level, player, 24)' in t)
