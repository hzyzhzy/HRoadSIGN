package heishan.traffic;

import com.google.gson.*;
import java.util.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import static heishan.traffic.TrafficNetwork.Point;

final class CityNames {
    record Name(String name,List<Point> points,boolean district) {
        Point center() {
            double x=0,z=0;
            for (Point point:points) { x+=point.x(); z+=point.z(); }
            return new Point(x/points.size(),0,z/points.size());
        }

        String importKey() {
            try {
                var digest=MessageDigest.getInstance("SHA-256");
                digest.update((byte)(district?1:0));
                digest.update(name.getBytes(StandardCharsets.UTF_8));
                var coordinates=ByteBuffer.allocate(3*Double.BYTES);
                for (Point p:points) {
                    coordinates.clear();
                    coordinates.putDouble(p.x()).putDouble(p.y()).putDouble(p.z());
                    digest.update(coordinates.array());
                }
                return HexFormat.of().formatHex(digest.digest());
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
        }

        boolean contains(Point position) {
            if (district) {
                boolean inside=false;
                for (int i=0,j=points.size()-1;i<points.size();j=i++) {
                    Point a=points.get(i),b=points.get(j);
                    if ((a.z()>position.z())!=(b.z()>position.z()) &&
                        position.x()<(b.x()-a.x())*(position.z()-a.z())/(b.z()-a.z())+a.x()) inside=!inside;
                }
                return inside;
            }
            return distance(position)<6;
        }

        double distance(Point p) {
            double best=Double.POSITIVE_INFINITY;
            for (int i=1;i<points.size();i++) {
                Point a=points.get(i-1),b=points.get(i);
                double dx=b.x()-a.x(),dz=b.z()-a.z();
                double length=dx*dx+dz*dz;
                if (length<1e-7) continue;
                double t=Math.max(0,Math.min(1,((p.x()-a.x())*dx+(p.z()-a.z())*dz)/length));
                double dy=p.y()-(a.y()+(b.y()-a.y())*t)-1;
                if (Math.abs(dy)>6) continue;
                best=Math.min(best,Math.hypot(Math.hypot(p.x()-a.x()-t*dx,p.z()-a.z()-t*dz),dy));
            }
            return best;
        }
    }

    static boolean validDistrict(List<Point> points) {
        double area=0;
        for (int i=0;i<points.size();i++) {
            Point a=points.get(i),b=points.get((i+1)%points.size());
            if (a.distance(b)<.01) return false;
            area+=(a.x()-points.get(0).x())*(b.z()-points.get(0).z())
                -(b.x()-points.get(0).x())*(a.z()-points.get(0).z());
            for (int j=i+2;j<points.size();j++) {
                if (i==0 && j==points.size()-1) continue;
                Point c=points.get(j),d=points.get((j+1)%points.size());
                if (side(a,b,c)*side(a,b,d)<0 && side(c,d,a)*side(c,d,b)<0) return false;
            }
        }
        return Math.abs(area)>=2;
    }

    private static double side(Point a,Point b,Point p) {
        return (b.x()-a.x())*(p.z()-a.z())-(b.z()-a.z())*(p.x()-a.x());
    }

    static List<Name> read(JsonElement value) {
        if (value==null || !value.isJsonArray()) return List.of();
        var out=new ArrayList<Name>();
        for (var item:value.getAsJsonArray()) {
            if (out.size()>=1024) break;
            try {
                var obj=item.getAsJsonObject();
                String name=obj.get("name").getAsString().strip();
                boolean district=obj.get("district").getAsBoolean();
                var points=new ArrayList<Point>();
                for (var vertex:obj.getAsJsonArray("points")) {
                    var p=vertex.getAsJsonArray();
                    double x=p.get(0).getAsDouble(),y=p.get(1).getAsDouble(),z=p.get(2).getAsDouble();
                    if (!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)||
                        Math.abs(x)>30_000_000||Math.abs(z)>30_000_000||points.size()>=4096) {
                        points.clear(); break;
                    }
                    points.add(new Point(x,y,z));
                }
                if (!name.isEmpty() && name.length()<=48 && points.size()>=(district?3:2))
                    out.add(new Name(name,List.copyOf(points),district));
            } catch (RuntimeException invalid) {
                // Read the remaining names if one entry is malformed.
            }
        }
        return List.copyOf(out);
    }

    record Saved(List<Name> local,Map<String,String> imported) {}

    static Saved readSaved(JsonElement root) {
        if (!root.isJsonObject()) return new Saved(read(root),Map.of());
        JsonObject document=root.getAsJsonObject();
        var changes=new LinkedHashMap<String,String>();
        if (document.get("imported") instanceof JsonObject imported) for (var entry:imported.entrySet()) {
            if (changes.size()>=4096) break;
            if (!entry.getKey().matches("[0-9a-f]{64}:[0-9]{1,4}") || !(entry.getValue() instanceof JsonPrimitive value)
                || !value.isString() || value.getAsString().length()>48) continue;
            changes.put(entry.getKey(),value.getAsString());
        }
        return new Saved(read(document.get("local")),Map.copyOf(changes));
    }

    static JsonElement writeSaved(List<Name> local,Map<String,String> changes) {
        if (changes.isEmpty()) return write(local);
        JsonObject document=new JsonObject();
        document.add("local",write(local));
        JsonObject imported=new JsonObject();
        changes.entrySet().stream().sorted(Map.Entry.comparingByKey())
            .forEach(entry->imported.addProperty(entry.getKey(),entry.getValue()));
        document.add("imported",imported);
        return document;
    }

    static JsonArray write(List<Name> names) {
        var out=new JsonArray();
        for (Name name:names) {
            var item=new JsonObject();
            item.addProperty("name",name.name());
            item.addProperty("district",name.district());
            var points=new JsonArray();
            for (Point p:name.points()) {
                var point=new JsonArray();
                point.add(p.x()); point.add(p.y()); point.add(p.z());
                points.add(point);
            }
            item.add("points",points);
            out.add(item);
        }
        return out;
    }
}
