package com.hzy.lupai.client;

/**
 * 道路标牌牌面到编辑器屏幕矩形的精确取景。
 * 相机正对牌面法线，靠平行于牌面的眼位平移实现离轴取景，牌面四角保持轴对齐矩形。
 * 所有长度单位为方块格；屏幕坐标单位与传入的视口宽高一致，原点在左上、Y 向下。
 * 矩形牌面的四角在牌面与目标矩形同宽高比时命中目标角；宽高比不同时让牌面的长边贴合目标对应边，
 * 居中并使四角到目标四角的最大误差最小。
 */
public final class RoadSignPreviewCamera {
    private RoadSignPreviewCamera() {
    }

    /** 牌面正面设计框：中心、宽高和水平朝外法线（法线不必预先归一化）。 */
    public record Plate(double centerX, double centerY, double centerZ,
                        double width, double height, double normalX, double normalZ) {
        public Plate {
            if (!Double.isFinite(centerX) || !Double.isFinite(centerY) || !Double.isFinite(centerZ)
                    || !Double.isFinite(width) || !Double.isFinite(height)
                    || !(width > 0.0) || !(height > 0.0)) {
                throw new IllegalArgumentException("牌面中心必须有限且宽高必须为正");
            }
            double len = Math.hypot(normalX, normalZ);
            if (!(len > 1e-9) || !Double.isFinite(len)) {
                throw new IllegalArgumentException("牌面法线必须是水平非零向量");
            }
            normalX /= len;
            normalZ /= len;
        }

        /** 从牌前看向牌面时，屏幕上向右对应的世界方向。 */
        public double rightX() { return normalZ; }
        public double rightZ() { return -normalX; }
    }

    public record Point(double x, double y) {
    }

    public record ScreenBox(double left, double top, double right, double bottom) {
        public ScreenBox {
            if (!Double.isFinite(left) || !Double.isFinite(top) || !Double.isFinite(right) || !Double.isFinite(bottom)
                    || !(right > left) || !(bottom > top)) {
                throw new IllegalArgumentException("屏幕矩形必须有限且宽高为正");
            }
        }

        public double width() { return right - left; }
        public double height() { return bottom - top; }
        public double centerX() { return (left + right) * 0.5; }
        public double centerY() { return (top + bottom) * 0.5; }
    }

    /** Minecraft 相机参数；yaw/pitch 为角度，fovDeg 为 Minecraft 的竖直 FOV。 */
    public record Pose(double eyeX, double eyeY, double eyeZ,
                       float yawDeg, float pitchDeg, float fovDeg, double distance) {
    }

    public record ProjectedPlate(Point topLeft, Point topRight, Point bottomRight, Point bottomLeft,
                                 ScreenBox bounds) {
    }

    public record Fit(Pose pose, ProjectedPlate projection, double maxCornerErrorPx) {
    }

    public static ScreenBox box(double left, double top, double width, double height) {
        return new ScreenBox(left, top, left + width, top + height);
    }

    /**
     * 求让牌面四角到目标四角的最大误差最小的正对相机。
     * target 与 viewWidth/viewHeight 必须使用同一坐标单位；编辑器可直接用 GUI 逻辑坐标
     * （left/top/width/height 与 this.width/this.height），也可全部换成 framebuffer 像素。
     * 牌面与 target 同宽高比时四角落在 target 四角，整数像素取整带来每角不超过约 0.25 px 的偏差。
     * 宽高比不同时保持牌面长边贴合 target 对应边且中心重合；调用方若要求牌面完整落在目标内，
     * 需传入与牌面同宽高比的目标矩形（编辑器的 pw/ph 由 aspect 计算，满足该条件）。
     */
    public static Pose solveCamera(Plate plate, ScreenBox target, int viewWidth, int viewHeight, float fovDeg) {
        if (viewWidth <= 0 || viewHeight <= 0) {
            throw new IllegalArgumentException("视口宽高必须为正");
        }
        if (!(fovDeg > 0f && fovDeg < 180f) || !Float.isFinite(fovDeg)) {
            throw new IllegalArgumentException("FOV 必须在 (0, 180) 度内");
        }
        double tanV = Math.tan(Math.toRadians(fovDeg) * 0.5);
        double tanH = tanV * (double) viewWidth / (double) viewHeight;
        double distW = plate.width() * viewHeight / (2.0 * target.width() * tanV);
        double distH = plate.height() * viewHeight / (2.0 * target.height() * tanV);
        // 两个方向各自贴合时的最大角误差之比为短边/长边，因此长边贴合才使四角最大误差最小。
        double distance = plate.width() >= plate.height() ? distW : distH;
        double ndcX = (target.centerX() - viewWidth * 0.5) / (viewWidth * 0.5);
        double ndcY = (viewHeight * 0.5 - target.centerY()) / (viewHeight * 0.5);
        double offsetRight = -ndcX * distance * tanH;
        double offsetUp = -ndcY * distance * tanV;
        double nx = plate.normalX(), nz = plate.normalZ();
        double eyeX = plate.centerX() + nx * distance + plate.rightX() * offsetRight;
        double eyeY = plate.centerY() + offsetUp;
        double eyeZ = plate.centerZ() + nz * distance + plate.rightZ() * offsetRight;
        float yaw = (float) Math.toDegrees(Math.atan2(nx, -nz));
        return new Pose(eyeX, eyeY, eyeZ, yaw, 0f, fovDeg, distance);
    }

    /** 按实际 Minecraft 视角参数把牌面四角投到屏幕，结果直接与目标矩形比对。 */
    public static ProjectedPlate project(Pose pose, Plate plate, int viewWidth, int viewHeight) {
        Point tl = projectPlatePoint(pose, plate, viewWidth, viewHeight, 0.0, 0.0);
        Point tr = projectPlatePoint(pose, plate, viewWidth, viewHeight, 1.0, 0.0);
        Point br = projectPlatePoint(pose, plate, viewWidth, viewHeight, 1.0, 1.0);
        Point bl = projectPlatePoint(pose, plate, viewWidth, viewHeight, 0.0, 1.0);
        double minX = Math.min(Math.min(tl.x(), tr.x()), Math.min(br.x(), bl.x()));
        double maxX = Math.max(Math.max(tl.x(), tr.x()), Math.max(br.x(), bl.x()));
        double minY = Math.min(Math.min(tl.y(), tr.y()), Math.min(br.y(), bl.y()));
        double maxY = Math.max(Math.max(tl.y(), tr.y()), Math.max(br.y(), bl.y()));
        return new ProjectedPlate(tl, tr, br, bl, new ScreenBox(minX, minY, maxX, maxY));
    }

    /** 牌面归一化坐标 (u=0 左、v=0 顶) 对应的屏幕点，与 quad() 的 UV 方向一致。 */
    public static Point projectPlatePoint(Pose pose, Plate plate, int viewWidth, int viewHeight, double u, double v) {
        double localX = (u - 0.5) * plate.width();
        double localY = (0.5 - v) * plate.height();
        double worldX = plate.centerX() + plate.rightX() * localX;
        double worldY = plate.centerY() + localY;
        double worldZ = plate.centerZ() + plate.rightZ() * localX;
        return projectWorldPoint(pose, worldX, worldY, worldZ, viewWidth, viewHeight);
    }

    public static Point projectWorldPoint(Pose pose, double worldX, double worldY, double worldZ,
                                          int viewWidth, int viewHeight) {
        double yaw = Math.toRadians(pose.yawDeg());
        double pitch = Math.toRadians(pose.pitchDeg());
        double cosPitch = Math.cos(pitch);
        double fx = -Math.sin(yaw) * cosPitch;
        double fy = -Math.sin(pitch);
        double fz = Math.cos(yaw) * cosPitch;
        double horizontal = Math.hypot(fx, fz);
        double rx, rz;
        if (horizontal > 1e-9) {
            rx = -fz / horizontal;
            rz = fx / horizontal;
        } else {
            rx = 1.0;
            rz = 0.0;
        }
        double upX = -fx * fy / Math.max(horizontal, 1e-9);
        double upY = horizontal;
        double upZ = -fz * fy / Math.max(horizontal, 1e-9);
        double relX = worldX - pose.eyeX();
        double relY = worldY - pose.eyeY();
        double relZ = worldZ - pose.eyeZ();
        double depth = fx * relX + fy * relY + fz * relZ;
        if (!(depth > 1e-9)) {
            throw new IllegalArgumentException("牌面顶点落在相机后方");
        }
        double camX = rx * relX + rz * relZ;
        double camY = upX * relX + upY * relY + upZ * relZ;
        double tanV = Math.tan(Math.toRadians(pose.fovDeg()) * 0.5);
        double tanH = tanV * (double) viewWidth / (double) viewHeight;
        double ndcX = camX / (depth * tanH);
        double ndcY = camY / (depth * tanV);
        return new Point((ndcX + 1.0) * 0.5 * viewWidth, (1.0 - ndcY) * 0.5 * viewHeight);
    }

    public static Fit fit(Plate plate, ScreenBox target, int viewWidth, int viewHeight, float fovDeg) {
        Pose pose = solveCamera(plate, target, viewWidth, viewHeight, fovDeg);
        ProjectedPlate projection = project(pose, plate, viewWidth, viewHeight);
        return new Fit(pose, projection, maxCornerError(projection, target));
    }

    public static double maxCornerError(ProjectedPlate projection, ScreenBox target) {
        double e1 = distance(projection.topLeft(), new Point(target.left(), target.top()));
        double e2 = distance(projection.topRight(), new Point(target.right(), target.top()));
        double e3 = distance(projection.bottomRight(), new Point(target.right(), target.bottom()));
        double e4 = distance(projection.bottomLeft(), new Point(target.left(), target.bottom()));
        return Math.max(Math.max(e1, e2), Math.max(e3, e4));
    }

    private static double distance(Point a, Point b) {
        return Math.hypot(a.x() - b.x(), a.y() - b.y());
    }
}
