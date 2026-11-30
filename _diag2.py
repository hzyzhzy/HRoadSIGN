# -*- coding: utf-8 -*-
import io

# ---------------- 1) SignBlock.use 加诊断日志
p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\block\SignBlock.java'
s = io.open(p, encoding='utf-8').read()
old = '''        BlockEntity be = level.getBlockEntity(pos);
        SignBlockEntity sbe = (be instanceof SignBlockEntity s) ? s : null;
        ItemStack held = player.getItemInHand(hand);
'''
new = '''        BlockEntity be = level.getBlockEntity(pos);
        SignBlockEntity sbe = (be instanceof SignBlockEntity s) ? s : null;
        ItemStack held = player.getItemInHand(hand);
        com.hzy.lupai.Lupai.LOG.info("SignBlock.use: side={} pos={} kind={} be={} held={} tool={} mtr={}",
                level.isClientSide, pos, kind, (sbe != null),
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()),
                (held.getItem() instanceof ISignTool), isMtrTool(held));
'''
assert old in s
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('SignBlock log ok')

# ---------------- 2) 探针 /player/use 返回命中信息
q = r'C:\Users\hzy\mcstudio\probe-mod\src\main\java\com\example\mcdevprobe\ClientProbe.java'
t = io.open(q, encoding='utf-8').read()
old2 = '''            } else {
                mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            }
            return null;
        });
        sendJson(ex, 200, "{\\"ok\\":true}");
    }'''
new2 = '''            } else {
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
if old2 not in t:
    print('WARN: probe pattern not found')
else:
    t = t.replace(old2, new2, 1)
    io.open(q, 'w', encoding='utf-8', newline='\n').write(t)
    print('probe hit info ok')
