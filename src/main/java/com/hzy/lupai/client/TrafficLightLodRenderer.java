package com.hzy.lupai.client;

import com.hzy.lupai.block.TrafficLightBlockEntity;
import com.hzy.lupai.client.traffic.TrafficPulseSignals;
import com.hzy.lupai.data.SignContent;

import java.util.Map;
import java.util.WeakHashMap;

import static com.hzy.lupai.block.TrafficLightBlockEntity.*;

final class TrafficLightLodRenderer {
    private TrafficLightLodRenderer() {}

    private static final Map<SignLodIndex.Entry, Phase> PHASES = new WeakHashMap<>();
    private static final class Phase {
        long tick = Long.MIN_VALUE;
        double[] junction;
        int external;
    }

    static void remember(TrafficLightBlockEntity be) {
        SignLodIndex.remember(be, SignLodIndex.Kind.SIGNAL, be.getFacing(), be.isHorizontal() ? 1 : 0, be.getArmLength());
    }

    static void draw(OctaLod lod, SignLodIndex.Entry e, long tick) {
        int len = e.slots().length;
        boolean horizontal = e.flags() == 1, ns = (e.facing() & 1) == 0;
        lod.post(0, POLE_BOTTOM, POLE_TOP, .92f);
        lod.rail(ARM_ROOT_X - len, .58f, ARM_Y, .36f);
        Phase phase = null;
        for (int i = 0; i < len; i++) {
            int kind = e.slots()[i];
            if (kind == SLOT_EMPTY) continue;
            float x = -SLOT_X_BASE - i;
            float radius = TrafficLightRenderer.armRadiusAt(i, len);
            float z = radius * 1.35f + .023f;
            switch (kind) {
                case SLOT_SIGN -> lod.part(OctaLod.CAMERA, x, ARM_Y, z, GantryRenderer.CAPTURE_W, GantryRenderer.CAPTURE_H, .03f);
                case SLOT_ROADNAME -> lod.part(OctaLod.ROAD, x, ARM_Y, z, 2.565f, .95f, .03f);
                case SLOT_ROUND -> lod.part(OctaLod.ROUND, x, ARM_Y, z, 1.125f, 1.125f, .03f);
                case SLOT_LIGHT_FULL, SLOT_LIGHT_LEFT, SLOT_LIGHT_STRAIGHT, SLOT_LIGHT_RIGHT -> {
                    if (phase == null) {
                        phase = PHASES.computeIfAbsent(e, ignored -> new Phase());
                        if (phase.tick != tick) {
                            if (phase.tick == Long.MIN_VALUE || phase.tick / 100 != tick / 100) {
                                phase.junction = SignContent.nearestJunction(e.x()+.5, e.z()+.5, e.facing(), e.y());
                            }
                            phase.external = phase.junction == null ? -1 : TrafficPulseSignals.resolve(
                                    phase.junction[0], phase.junction[1], ns, tick);
                            phase.tick = tick;
                        }
                    }
                    String color = phase.external < 0 ? cycleColor(tick, ns, kind)
                            : phase.external == 0 ? "g" : phase.external == 1 ? "y" : "r";
                    int rgb = switch (color) { case "g" -> 0x6effa0; case "y" -> 0xffe878; default -> 0xff6048; };
                    float scale = LAMP_SCALE * (horizontal ? .9f : 1f);
                    float offset = (color.equals("g") ? -.33f : color.equals("r") ? .33f : 0) * scale;
                    float w = .318f * scale, h = LAMP_HEIGHT * scale;
                    float center = radius + .025f + .231f * scale;
                    lod.part(horizontal ? OctaLod.HORIZONTAL : OctaLod.VERTICAL, x, ARM_Y, center,
                            horizontal ? h : w, horizontal ? w : h, .46f * scale);
                    lod.emit(OctaLod.LENS, horizontal ? x-offset : x, horizontal ? ARM_Y : ARM_Y+offset,
                            center + .23f * scale + .01f, .262f * scale, .262f * scale, rgb);
                }
            }
        }
    }
}
