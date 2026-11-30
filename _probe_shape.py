# -*- coding: utf-8 -*-
import io

p = r'C:\Users\hzy\mcstudio\probe-mod\src\main\java\com\example\mcdevprobe\ClientProbe.java'
s = io.open(p, encoding='utf-8').read()

if '"/world/shape"' in s:
    print('already')
    raise SystemExit

s = s.replace('            route("/player/use", ClientProbe::handleUse);',
              '            route("/player/use", ClientProbe::handleUse);\n'
              '            route("/world/shape", ClientProbe::handleShape);', 1)

anchor = '''    /** 世界里"用"一次（右键）：有效命中就 useItemOn，否则 useItem */'''
assert anchor in s

add = '''    /** 查某个方块的形状包围盒（排查"点了没反应"用）：/world/shape?x=40&y=80&z=10 */
    private static void handleShape(HttpExchange ex) throws Exception {
        String q = ex.getRequestURI().getQuery();
        int x = 0, y = 0, z = 0;
        if (q != null) {
            for (String part : q.split("&")) {
                String[] kv = part.split("=");
                if (kv.length != 2) continue;
                int v = (int) Math.floor(Double.parseDouble(kv[1]));
                if ("x".equals(kv[0])) x = v;
                else if ("y".equals(kv[0])) y = v;
                else if ("z".equals(kv[0])) z = v;
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            sendJson(ex, 200, "{\\"ok\\":false,\\"why\\":\\"no level\\"}");
            return;
        }
        net.minecraft.core.BlockPos bp = new net.minecraft.core.BlockPos(x, y, z);
        var state = mc.level.getBlockState(bp);
        var shape = state.getShape(mc.level, bp);
        var b = shape.bounds();
        StringBuilder sb = new StringBuilder();
        sb.append("{\\"ok\\":true");
        sb.append(",\\"block\\":\\"").append(net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getKey(state.getBlock())).append("\\"");
        sb.append(",\\"state\\":\\"").append(state.toString().replace("\\"", "'")).append("\\"");
        sb.append(",\\"empty\\":").append(shape.isEmpty());
        sb.append(",\\"min\\":[")
                .append(String.format(java.util.Locale.ROOT, "%.3f", b.minX + x)).append(",")
                .append(String.format(java.util.Locale.ROOT, "%.3f", b.minY + y)).append(",")
                .append(String.format(java.util.Locale.ROOT, "%.3f", b.minZ + z)).append("]");
        sb.append(",\\"max\\":[")
                .append(String.format(java.util.Locale.ROOT, "%.3f", b.maxX + x)).append(",")
                .append(String.format(java.util.Locale.ROOT, "%.3f", b.maxY + y)).append(",")
                .append(String.format(java.util.Locale.ROOT, "%.3f", b.maxZ + z)).append("]");
        sb.append("}");
        sendJson(ex, 200, sb.toString());
    }

''' + anchor

s = s.replace(anchor, add, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('probe shape endpoint added')
