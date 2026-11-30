# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\probe-mod\src\main\java\com\example\mcdevprobe\ClientProbe.java'
s = io.open(p, encoding='utf-8').read()

old = '''    /** 世界里"用"一次（右键）：有效命中就 useItemOn，否则 useItem */
    private static void handleUse(HttpExchange ex) throws Exception {
        onMain(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null || mc.gameMode == null) return null;
            net.minecraft.world.phys.HitResult hit = mc.hitResult;
            if (hit instanceof net.minecraft.world.phys.BlockHitResult bhr) {
                mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, bhr);
            } else {
                mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            }
            return null;
        });
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        net.minecraft.world.phys.HitResult hr = Minecraft.getInstance().hitResult;
        out.addProperty("hit", hr == null ? "NULL" : hr.getType().name());
        if (hr instanceof net.minecraft.world.phys.BlockHitResult b) {
            out.addProperty("pos", b.getBlockPos().toShortString());
            out.addProperty("face", b.getDirection().name());
        }
        sendJson(ex, 200, out.toString());
    }'''

assert old in s, 'handleUse pattern not found'

new = '''    /**
     * 世界里"用"一次（右键）。
     * 不用 mc.hitResult（它在无人操作时会停在陈旧值 / MISS），自己从眼睛打一条射线，
     * 命中方块就 useItemOn，否则 useItem。?reach= 可调。
     */
    private static void handleUse(HttpExchange ex) throws Exception {
        String q = ex.getRequestURI().getQuery();
        double reach = 6.0;
        if (q != null) {
            for (String part : q.split("&")) {
                String[] kv = part.split("=");
                if (kv.length == 2 && "reach".equals(kv[0])) {
                    reach = Double.parseDouble(kv[1]);
                }
            }
        }
        final double reachF = reach;
        java.util.concurrent.atomic.AtomicReference<String> info =
                new java.util.concurrent.atomic.AtomicReference<>("{}");
        onMain(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null || mc.gameMode == null) return null;
            var eye = mc.player.getEyePosition(1.0f);
            var look = mc.player.getViewVector(1.0f);
            var end = eye.add(look.scale(reachF));
            var bhr = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, end,
                    net.minecraft.world.level.ClipContext.Block.OUTLINE,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
            StringBuilder sb = new StringBuilder("{\\"type\\":\\"" + bhr.getType().name() + "\\"");
            sb.append(",\\"eye\\":[")
                    .append(String.format(java.util.Locale.ROOT, "%.2f", eye.x)).append(",")
                    .append(String.format(java.util.Locale.ROOT, "%.2f", eye.y)).append(",")
                    .append(String.format(java.util.Locale.ROOT, "%.2f", eye.z)).append("]");
            if (bhr.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                sb.append(",\\"pos\\":\\"").append(bhr.getBlockPos().toShortString()).append("\\"");
                sb.append(",\\"face\\":\\"").append(bhr.getDirection().name()).append("\\"");
                sb.append("}");
                mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, bhr);
            } else {
                sb.append("}");
                mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            }
            info.set(sb.toString());
            return null;
        });
        Thread.sleep(300);
        sendJson(ex, 200, info.get());
    }'''

s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('handleUse rewritten')
