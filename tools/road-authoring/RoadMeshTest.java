package com.hzy.lupai.client.road;

import com.hzy.lupai.render.ObjModel;
import com.hzy.lupai.road.RoadCurve;
import com.hzy.lupai.road.RoadData.*;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import java.util.List;

public class RoadMeshTest {
    static Vec3 vec(float[] v, int i) { return new Vec3(v[i], v[i+1], v[i+2]); }
    public static void main(String[] args) throws Exception {
        var cell = new Cell(0, 0, 0, null);
        float[] top = {0,1,0,0,0,0,1,0, 0,1,1,0,1,0,1,0, 1,1,1,1,1,0,1,0, 1,1,0,1,0,0,1,0};
        for (var f : Direction.Plane.HORIZONTAL) for (int d = 0; d < 24; d++) {
            Vec3 from = new Vec3(10000000, 70, -20000000);
            var curve = RoadCurve.between(from, from.add(RoadCurve.direction(d).scale(8)), d, d, 0, 0, 0, 0);
            var t = new Template("top",1,1,1,List.of(cell), f);
            var out = new RoadSurfaceRenderer.Floats();
            RoadSurfaceRenderer.emit(out, new RoadModelCapture.Quad(null, null, false, -1, top), curve, t, cell, 7, 8, from, false, null);
            float[] v = out.array();
            assert v.length == 80;
            for (int k = 0; k < 10; k++) {
                assert Float.floatToRawIntBits(v[10+k]) == Float.floatToRawIntBits(v[40+k]);
                assert Float.floatToRawIntBits(v[20+k]) == Float.floatToRawIntBits(v[70+k]);
            }
            for (int i = 0; i < v.length; i += 40) {
                var a = vec(v, i); var b = vec(v, i+10); var c = vec(v, i+20);
                assert b.subtract(a).cross(c.subtract(a)).dot(vec(v, i+5)) > .49 : f + " " + d;
                for (int k = i; k < i + 40; k += 10) {
                    double u = v[k+3]-.5, z = v[k+4]-.5;
                    double expected = u*f.getStepX() + z*f.getStepZ() + 7.5;
                    assert Math.abs(vec(v,k).dot(RoadCurve.direction(d)) - expected) < 1e-5;
                }
            }
        }
        System.out.println("PASS winding/UV 4 capture directions x 24 road directions at large coordinates");
        var curve = RoadCurve.between(Vec3.ZERO, new Vec3(-20, 3, 20), 0, 6, 9, 80, 3, 7);
        var t = new Template("obj",1,1,3,List.of(cell));
        for (String id : List.of("guardrail_double_wave", "fishbone_line_a", "road_stud", "street_lamp", "festival_pole", "lamp_magnolia")) {
            try (var stream = RoadMeshTest.class.getResourceAsStream("/assets/lupai/models/decor/" + id + ".obj")) {
                assert stream != null;
                var model = ObjModel.load(stream);
                var sink = new RoadModelCapture();
                model.feedLocal(sink, 0, false, 1,1,1,1);
                assert sink.faces.size() == model.faceCount() && !sink.faces.isEmpty();
                var out = new RoadSurfaceRenderer.Floats();
                if (id.startsWith("guardrail")) {
                    sink.seatRail();
                    double min = 100;
                    for (var face : sink.faces) for (int i=1; i<32; i+=8) min = Math.min(min,face.vertices()[i]);
                    assert min == 0;
                }
                for (var face : sink.faces) RoadSurfaceRenderer.emit(out, face, curve, t, cell, 4, 10, Vec3.ZERO, false, null);
                float[] v = out.array();
                assert v.length >= model.faceCount()*40 && v.length%40 == 0;
                for (int i = 0; i < v.length; i+=10) for (int k = 0; k < 8; k++) assert Float.isFinite(v[i+k]);
                System.out.println("PASS " + id + " faces=" + sink.faces.size() + " roadQuads=" + v.length / 40);
            }
        }
    }
}
