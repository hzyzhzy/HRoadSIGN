package com.hzy.lupai.road;

import net.minecraft.world.phys.Vec3;

/**
 * 独立数值回归：不启动游戏、不加载世界、不读存档。只用公开的 RoadCurve API 与 Vec3。
 * 编译运行见同目录 run.ps1（javac --release 17，输出隔离到 build/road-curve/）。
 */
public final class RoadCurveTest {
    private static int assertions;

    public static void main(String[] args) {
        long started = System.nanoTime();
        testAngles();
        System.out.println("PASS 角度与 24 向：snap 全周、direction 单位长度与四正方向");
        testStraightAndGradeDirection();
        System.out.println("PASS 直线、正反切向、纵坡转号与输入夹限");
        testBank();
        testFrames();
        System.out.println("PASS 超高：右转左外高、左转右外高、S 弯换外缘、端点平顺归零");
        testVerticalCurve();
        System.out.println("PASS 纵曲线：端点高程/坡度、半径倒数曲率、自动/饱和/夹限、相容坡度不越界");
        testArcLengthAndReverse();
        System.out.println("PASS 水平弧长定标、t 夹限与整条三维线形逆向对称");
        testCombinatorialDirectionsAndRobustness();
        System.out.println("PASS 24×24 方向组合单调不回头、退化与极端输入无 NaN");
        System.out.printf("ALL PASS  %d assertions  %.1f ms%n", assertions, (System.nanoTime() - started) / 1.0e6);
    }

    private static void testFrames() {
        for (int i = 0; i < 24; i++) {
            Vec3 dir = RoadCurve.direction(i);
            RoadCurve c = RoadCurve.between(Vec3.ZERO, dir.scale(24), i, i, 0, 0, 0, 0);
            near(c.frame(1, 0, 0).forward().dot(dir), 1, 1e-10, "终点不能反向");
        }
        RoadCurve c = RoadCurve.between(Vec3.ZERO, new Vec3(-20, 3, 20), 0, 6, 12, 0, 7, 4);
        for (int i = 0; i <= 100; i++) {
            double t = i / 100.;
            var f = c.frame(t, 0, 0);
            near(f.right().cross(f.forward()).dot(f.up()), 1, 1e-10, "横断面正交");
            near(f.right().dot(f.forward()), 0, 1e-10, "横轴与切线垂直");
            near(c.frame(t, 2, 1).position().distanceTo(f.position().add(f.right().scale(2)).add(f.up())), 0, 1e-10, "构件偏移");
        }
        truth(c.frame(.5, 0, 0).right().y < -.05, "右转外侧抬高");
    }

    private static void testAngles() {
        int[] exact = {0, 1, 2, 3, 6, 12, 18, 21, 23, 18, 0, 12};
        // 0°,15°,30°,45°,90°,180°,270°,315°,-15°,-90°,359°,-180°
        int[] yaws = {0, 15, 30, 45, 90, 180, 270, 315, -15, -90, 359, -180};
        for (int i = 0; i < yaws.length; i++) {
            nearInt(RoadCurve.snap(yaws[i]), exact[i], "snap(" + yaws[i] + ")");
        }
        for (int yaw = -1080; yaw <= 1080; yaw++) {
            int expected = Math.floorMod((int) Math.round(yaw / 15.0), 24);
            nearInt(RoadCurve.snap((float) yaw), expected, "snap 整周扫描 " + yaw);
        }
        float[] special = {7.5f, -7.5f, 7.499f, 7.501f, -7.499f, -7.501f, 359.999f, -359.999f,
                720.0f + 90.0f, -720.0f - 90.0f, -0.0f};
        int[] specialExpected = {1, 0, 0, 1, 0, 23, 0, 0, 6, 18, 0};
        for (int i = 0; i < special.length; i++) {
            nearInt(RoadCurve.snap(special[i]), specialExpected[i], "snap 边界 " + special[i]);
        }
        float[] weird = {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
                Float.MAX_VALUE, -Float.MAX_VALUE, Float.MIN_VALUE};
        for (float yaw : weird) {
            int s = RoadCurve.snap(yaw);
            truth(s >= 0 && s <= 23, "snap 非法/极大 yaw 仍应落在 0..23：" + yaw + "→" + s);
        }
        nearInt(RoadCurve.snap(Float.NaN), 0, "NaN→0");
        nearInt(RoadCurve.snap(Float.POSITIVE_INFINITY), 0, "+Inf→0");

        for (int k = -48; k <= 71; k++) {
            int norm = Math.floorMod(k, 24);
            double angle = Math.toRadians(norm * 15.0);
            Vec3 v = RoadCurve.direction(k);
            near(v.x(), -Math.sin(angle), 1e-14, "direction.x k=" + k);
            near(v.y(), 0.0, 0.0, "direction.y k=" + k);
            near(v.z(), Math.cos(angle), 1e-14, "direction.z k=" + k);
            near(v.length(), 1.0, 1e-14, "direction 单位长度 k=" + k);
        }
        Vec3 south = RoadCurve.direction(0);
        Vec3 west = RoadCurve.direction(6);
        Vec3 north = RoadCurve.direction(12);
        Vec3 east = RoadCurve.direction(18);
        near(south.x(), 0.0, 1e-15, "k0 x"); near(south.z(), 1.0, 1e-15, "k0 +Z");
        near(west.x(), -1.0, 1e-15, "k6 -X"); near(west.z(), 0.0, 1e-15, "k6 z");
        near(north.x(), 0.0, 1e-15, "k12 x"); near(north.z(), -1.0, 1e-15, "k12 -Z");
        near(east.x(), 1.0, 1e-15, "k18 +X"); near(east.z(), 0.0, 1e-15, "k18 z");
    }

    private static void testStraightAndGradeDirection() {
        Vec3 a = new Vec3(10, 5, -3), b = new Vec3(10, 5, 17);
        RoadCurve straight = RoadCurve.between(a, b, 0, 12, 10.0, 0, 0, 0);
        near(straight.length(), 20.0, 1e-10, "直线水平长度");
        for (double t : new double[]{0, 0.1, 0.25, 0.5, 0.9, 1}) {
            Vec3 p = straight.point(t, 0);
            near(p.x(), 10.0, 1e-10, "直线中心 x");
            near(p.z(), -3.0 + 20.0 * t, 1e-10, "直线中心 z");
            near(p.y(), 5.0, 1e-12, "直线中心 y");
            near(straight.gradePercentAt(t), 0.0, 1e-10, "直线纵坡");
            near(straight.bankDegreesAt(t), 0.0, 0.0, "直线超高");
        }
        Vec3 rightSide = straight.point(0.5, 2.0);
        near(rightSide.x(), 8.0, 1e-10, "朝 +Z 的右侧是 -X");
        near(rightSide.y(), 5.0, 0.0, "无超高不抬升");
        Vec3 leftSide = straight.point(0.5, -2.0);
        near(leftSide.x(), 12.0, 1e-10, "负 right 在左侧");

        // 节点 dir=12 朝 -Z；沿 +Z 行驶与原方向相反，输入 +10% 必须变成 -10%。
        Vec3 high = new Vec3(0, 10, 0), low = new Vec3(0, 0, 100);
        RoadCurve down = RoadCurve.between(high, low, 12, 12, 0, 0, 10, 10);
        near(down.length(), 100.0, 1e-9, "下坡直线长度");
        near(down.gradePercentAt(0), -10.0, 1e-9, "D 端逆 dirA 转号");
        near(down.gradePercentAt(1), -10.0, 1e-9, "B 端逆 dirB 转号");
        near(down.point(0, 0).y(), 10.0, 1e-12, "下坡起点高程");
        near(down.point(1, 0).y(), 0.0, 1e-12, "下坡终点高程");
        near(down.point(0.5, 0).y(), 5.0, 1e-9, "下坡半程高程");
        RoadCurve up = RoadCurve.between(low, high, 12, 12, 0, 0, 10, 10);
        near(up.gradePercentAt(0), 10.0, 1e-9, "反向调用沿 dir12 为正上坡");
        near(up.point(0.25, 0).y(), 2.5, 1e-9, "反向上坡四分之一");
        near(up.point(1, 0).y(), 10.0, 1e-12, "反向上坡终点");

        // 同一条 +Z 直线：A 端与 dirA 同向，B 端与 dirB 反向，两个端点各自转号。
        RoadCurve mixed = RoadCurve.between(new Vec3(0, 4, 0), new Vec3(0, 1, 30),
                0, 12, 0, 0, 6, -8);
        near(mixed.length(), 30.0, 1e-10, "混合端点直线长度");
        near(mixed.gradePercentAt(0), 6.0, 1e-9, "顺向保留 gradeA");
        near(mixed.gradePercentAt(1), 8.0, 1e-9, "反向且输入为负时双重转号");

        RoadCurve clamped = RoadCurve.between(new Vec3(0, 0, 0), new Vec3(0, 0, 100),
                0, 0, 0, 0, 60, -75);
        near(clamped.gradePercentAt(0), 30.0, 1e-9, "gradeA 上限夹限");
        near(clamped.gradePercentAt(1), -30.0, 1e-9, "gradeB 下限夹限");
        double rAuto = 100.0 / (2.0 * Math.atan(0.3));
        relative(clamped.effectiveVerticalRadius(), rAuto, 1e-9, "±30% 自动半径 L/|Δθ|");
        for (int i = 0; i <= 500; i++) {
            double t = i / 500.0;
            double g = clamped.gradePercentAt(t);
            truth(g >= -30.0 - 1e-8 && g <= 30.0 + 1e-8, "±30% 相容反坡全段不越界 t=" + t + " g=" + g);
        }
        RoadCurve negative = RoadCurve.between(high, low, 12, 12, 0, 0, -60, -75);
        near(negative.gradePercentAt(0), 30.0, 1e-9, "反向负输入转正并夹到 30%");
        near(negative.gradePercentAt(1), 30.0, 1e-9, "反向负输入转正并夹到 30% (B)");
        RoadCurve infinities = RoadCurve.between(high, low, 12, 12, 0, 0,
                Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
        near(infinities.gradePercentAt(0), 30.0, 1e-9, "-Inf→-30 后反向转 +30");
        near(infinities.gradePercentAt(1), -30.0, 1e-9, "+Inf→+30 后反向转 -30");

        RoadCurve nans = RoadCurve.between(new Vec3(0, 0, 0), new Vec3(5, 0, 17),
                1, 17, Double.NaN, Double.NaN, Double.NaN, Double.NaN);
        near(nans.gradePercentAt(0), 0.0, 0.0, "NaN gradeA→0");
        near(nans.gradePercentAt(1), 0.0, 0.0, "NaN gradeB→0");
        near(nans.bankDegreesAt(0.3), 0.0, 0.0, "NaN bank→0");
        truth(Double.isInfinite(nans.effectiveVerticalRadius()), "零坡直段无需竖向曲率半径");
        for (double t : new double[]{0, 0.2, 0.5, 0.8, 1}) finitePoint(nans.point(t, 2), "NaN 参数曲线仍有限");
    }

    private static void testBank() {
        Vec3 a = new Vec3(0, 0, 0), b = new Vec3(-10, 0, 10);
        RoadCurve right = RoadCurve.between(a, b, 0, 6, 12.0, 0, 0, 0);
        truth(right.length() > Math.hypot(10, 10), "右转曲线水平弧长大于弦长");
        truth(right.curvatureAt(0.5) > 0.0, "从 +Z 转 -X 是右转，κh>0");
        double angle = right.bankDegreesAt(0.5);
        truth(angle > 1.0 && angle <= 12.0 + 1e-12, "右转中段产生有效超高：" + angle);
        Vec3 c = right.point(0.5, 0);
        Vec3 inner = right.point(0.5, 3);
        Vec3 outer = right.point(0.5, -3);
        truth(outer.y() > c.y() && c.y() > inner.y(), "右转：左侧外缘抬高，右侧内缘降低");
        near(outer.y() - c.y(), 3.0 * Math.tan(Math.toRadians(angle)), 1e-10, "右转外侧抬高量=3tanβ");
        near(c.y() - inner.y(), 3.0 * Math.tan(Math.toRadians(angle)), 1e-10, "右转内侧降低量=3tanβ");
        near(Math.hypot(inner.x() - c.x(), inner.z() - c.z()), 3.0, 1e-10, "right 横向格数不改尺度");
        near(Math.hypot(outer.x() - c.x(), outer.z() - c.z()), 3.0, 1e-10, "外侧横向格数不改尺度");
        Vec3 two = right.point(0.5, 2);
        near(Math.hypot(two.x() - c.x(), two.z() - c.z()), 2.0, 1e-10, "right=2 是右侧 2 格");
        // 点积：右侧位移应与切线成右手侧方向；用中心附近前进方向验证。
        Vec3 c0 = right.point(0.49, 0), c1 = right.point(0.51, 0);
        double fx = c1.x() - c0.x(), fz = c1.z() - c0.z();
        double len = Math.hypot(fx, fz);
        near((two.x() - c.x()) * (fx / len) + (two.z() - c.z()) * (fz / len), 0.0, 1e-10, "right 横向位移垂直切向");
        truth((two.x() - c.x()) * (-fz / len) + (two.z() - c.z()) * (fx / len) > 1.9, "right>0 在前进方向右侧");

        near(right.bankDegreesAt(0), 0.0, 0.0, "超高起点为 0");
        near(right.bankDegreesAt(1), 0.0, 0.0, "超高终点为 0");
        for (double r : new double[]{-5, -3, 0, 2, 4}) {
            near(right.point(0, r).y(), 0.0, 1e-12, "端点断面无横倾 y(0,r)");
            near(right.point(1, r).y(), 0.0, 1e-12, "端点断面无横倾 y(1,r)");
        }
        truth(right.bankDegreesAt(0.001) < right.bankDegreesAt(0.05), "起点附近平顺爬升");
        truth(right.bankDegreesAt(0.05) < right.bankDegreesAt(0.25), "继续平顺到峰值区域");
        truth(right.bankDegreesAt(0.999) < right.bankDegreesAt(0.95), "终点前平顺回落");
        truth(right.bankDegreesAt(0.95) < right.bankDegreesAt(0.75), "终点侧从峰值平顺下降");
        for (int i = 0; i <= 1000; i++) {
            double t = i / 1000.0;
            double ba = right.bankDegreesAt(t);
            truth(Double.isFinite(ba) && ba >= 0.0 && ba <= 12.0 + 1e-12, "超高角度始终有界");
        }

        RoadCurve flatRight = RoadCurve.between(a, b, 0, 6, 0.0, 0, 0, 0);
        for (double t : new double[]{0, 0.2, 0.5, 0.8, 1}) {
            Vec3 p = flatRight.point(t, 4.0);
            near(p.y(), 0.0, 1e-12, "bank=0 横断面不倾斜");
            near(flatRight.bankDegreesAt(t), 0.0, 0.0, "bank=0 角度为 0");
        }
        RoadCurve fifteen = RoadCurve.between(a, b, 0, 6, 15.0, 0, 0, 0);
        RoadCurve tooLarge = RoadCurve.between(a, b, 0, 6, 90.0, 0, 0, 0);
        truth(fifteen.bankDegreesAt(0.5) > angle && fifteen.bankDegreesAt(0.5) <= 15.0 + 1e-12, "bank=15 上限生效且大于12");
        near(tooLarge.bankDegreesAt(0.37), fifteen.bankDegreesAt(0.37), 1e-12, "bank>15 夹到15");
        near(tooLarge.point(0.37, -3).y(), fifteen.point(0.37, -3).y(), 1e-12, "超限 bank 点一致");
        RoadCurve negativeBank = RoadCurve.between(a, b, 0, 6, -9.0, 0, 0, 0);
        near(negativeBank.bankDegreesAt(0.5), 0.0, 0.0, "负 bank 夹到 0");
        near(negativeBank.point(0.5, -3).y(), 0.0, 1e-12, "负 bank 不产生反超高");

        RoadCurve left = RoadCurve.between(new Vec3(0, 0, 0), new Vec3(10, 0, 10), 0, 18, 12.0, 0, 0, 0);
        truth(left.curvatureAt(0.5) < 0.0, "从 +Z 转 +X 是左转，κh<0");
        double la = left.bankDegreesAt(0.5);
        truth(la > 1.0 && la <= 12.0 + 1e-12, "左转中也产生超高");
        Vec3 lc = left.point(0.5, 0), lRight = left.point(0.5, 3), lLeft = left.point(0.5, -3);
        truth(lRight.y() > lc.y() && lc.y() > lLeft.y(), "左转：右侧外缘抬高，左侧内缘降低");
        near(lRight.y() - lc.y(), 3.0 * Math.tan(Math.toRadians(la)), 1e-10, "左转外侧抬高量");
        near(right.point(0.25, -2).y(), left.point(0.25, 2).y(), 1e-10, "左右镜像超高同高");

        // 节点均沿 +X，但弦向 +Z：两端切向被选为 +X，产生一条拐点在中部的 S 形。
        RoadCurve s = RoadCurve.between(new Vec3(0, 0, 0), new Vec3(0, 0, 20), 18, 18, 10.0, 0, 0, 0);
        double kEarly = s.curvatureAt(0.25), kLate = s.curvatureAt(0.75);
        truth(kEarly * kLate < 0.0, "S 弯两端曲率反号：" + kEarly + "," + kLate);
        truth(Math.abs(s.curvatureAt(0.5)) < 1e-9, "S 弯中部拐点曲率归零");
        truth(s.bankDegreesAt(0.5) < 1e-9, "S 弯拐点横断不倾斜");
        for (double t : new double[]{0.25, 0.75}) {
            double k = s.curvatureAt(t);
            double bAngle = s.bankDegreesAt(t);
            truth(bAngle > 0.1, "S 弯弯曲区有超高 t=" + t);
            Vec3 mid = s.point(t, 0), rp = s.point(t, 3), lm = s.point(t, -3);
            truth((rp.y() - mid.y()) * k < 0.0, "正曲率降右侧，负曲率降左侧 t=" + t);
            truth((lm.y() - mid.y()) * k > 0.0, "外侧始终是曲率中心的另一侧 t=" + t);
            near(Math.abs(rp.y() - mid.y()), 3.0 * Math.tan(Math.toRadians(bAngle)), 1e-10, "S 弯抬升量");
            truth(rp.y() - mid.y() == -(lm.y() - mid.y()), "中心线为横断高度中点");
        }
        truth((s.point(0.25, 3).y() > 0) != (s.point(0.75, 3).y() > 0), "S 弯前后外缘左右对调");
        for (double t : new double[]{0, 1}) near(s.bankDegreesAt(t), 0.0, 0.0, "S 弯端部收零");
    }

    private static void testVerticalCurve() {
        Vec3 a = new Vec3(0, 0, 0), b = new Vec3(0, 5, 100);
        RoadCurve auto = RoadCurve.between(a, b, 0, 0, 0, 0, 0, 10);
        near(auto.length(), 100.0, 1e-9, "纵曲线对象水平长仍约100");
        double rAuto = auto.length() / Math.atan(0.1);
        relative(auto.effectiveVerticalRadius(), rAuto, 1e-9, "自动半径=L/|Δθ|");
        near(auto.point(0, 0).y(), 0.0, 1e-12, "自动纵曲线起点高程");
        near(auto.point(1, 0).y(), 5.0, 1e-9, "自动纵曲线终点高程");
        near(auto.gradePercentAt(0), 0.0, 1e-9, "自动起点坡度0%");
        near(auto.gradePercentAt(1), 10.0, 1e-9, "自动终点坡度10%");
        near(Math.abs(auto.verticalCurvatureAt(0)), 1.0 / rAuto, 1e-10, "自动端点密切圆半径=Reff");
        near(Math.abs(auto.verticalCurvatureAt(1)), 1.0 / rAuto, 1e-10, "自动另一端曲率一致");
        truth(auto.verticalCurvatureAt(0.5) > 0.0, "上坡坡度增加，竖向曲率为正");

        double previousKappa = 0.0;
        double previousT = -1.0;
        for (double r : new double[]{10000, 5000, 2000, 1000, 500, 300}) {
            RoadCurve c = RoadCurve.between(a, b, 0, 0, 0, r, 0, 10);
            near(c.effectiveVerticalRadius(), r, 1e-8, "未触限幅时有效半径就是配置值 r=" + r);
            near(c.point(0, 0).y(), 0.0, 1e-12, "配置 r=" + r + " 起点高程仍精确");
            near(c.point(1, 0).y(), 5.0, 1e-9, "配置 r=" + r + " 终点高程仍精确");
            near(c.gradePercentAt(0), 0.0, 1e-9, "配置 r=" + r + " 起点坡度仍精确");
            near(c.gradePercentAt(1), 10.0, 1e-9, "配置 r=" + r + " 终点坡度仍精确");
            double k0 = Math.abs(c.verticalCurvatureAt(0));
            double k1 = Math.abs(c.verticalCurvatureAt(1));
            relative(k0, 1.0 / r, 1e-9, "端点竖向密切曲率=1/R (0) r=" + r);
            relative(k1, 1.0 / r, 1e-9, "端点竖向密切曲率=1/R (1) r=" + r);
            truth(k0 > previousKappa, "半径越小端点曲率越大，R=" + r + " 实际配置生效");
            previousKappa = k0;
            double quarterY = c.point(0.25, 0).y();
            truth(quarterY != previousT, "半径真正改变纵断面形态 R=" + r);
            previousT = quarterY;
        }
        RoadCurve r500 = RoadCurve.between(a, b, 0, 0, 0, 500, 0, 10);
        RoadCurve r5000 = RoadCurve.between(a, b, 0, 0, 0, 5000, 0, 10);
        RoadCurve r10000 = RoadCurve.between(a, b, 0, 0, 0, 10000, 0, 10);
        double yAuto = auto.point(0.25, 0).y();
        truth(Math.abs(r500.point(0.25, 0).y() - r5000.point(0.25, 0).y()) > 1e-5, "500 与 5000 格半径曲线不同");
        truth(Math.abs(auto.point(0.25, 0).y() - r10000.point(0.25, 0).y()) > 1e-7, "自动与 10000 格曲线不同");
        truth(Math.abs(r500.gradePercentAt(0.25) - r5000.gradePercentAt(0.25)) > 1e-5, "半径改变沿程坡度");

        double tightR = rAuto / 4.0;
        RoadCurve atTight = RoadCurve.between(a, b, 0, 0, 0, tightR, 0, 10);
        for (double r : new double[]{0.01, 1, 100, 0.25 * tightR, tightR}) {
            RoadCurve capped = RoadCurve.between(a, b, 0, 0, 0, r, 0, 10);
            relative(capped.effectiveVerticalRadius(), tightR, 1e-9, "过小半径限到 Rauto/4 r=" + r);
            near(capped.verticalCurvatureAt(0), atTight.verticalCurvatureAt(0), 1e-12, "曲率限幅一致");
            near(capped.point(0.25, -2.5).y(), atTight.point(0.25, -2.5).y(), 1e-10, "限幅曲线点一致");
        }
        RoadCurve r250 = RoadCurve.between(a, b, 0, 0, 0, 250, 0, 10);
        RoadCurve r300 = RoadCurve.between(a, b, 0, 0, 0, 300, 0, 10);
        truth(r250.effectiveVerticalRadius() > 250.0, "250 格请求低于自动限幅阈值，实际值更大");
        near(r300.effectiveVerticalRadius(), 300.0, 1e-8, "300 格请求高于阈值，不被限幅");
        truth(Math.abs(r250.point(0.3, 0).y() - r300.point(0.3, 0).y()) > 1e-6, "跨过限幅阈值后半径重新生效");

        RoadCurve hugeRadius = RoadCurve.between(a, b, 0, 0, 0, 20000, 0, 10);
        RoadCurve infRadius = RoadCurve.between(a, b, 0, 0, 0, Double.POSITIVE_INFINITY, 0, 10);
        near(hugeRadius.effectiveVerticalRadius(), 10000.0, 1e-10, "radius>10000 夹到10000");
        near(hugeRadius.point(0.3, 1).y(), r10000.point(0.3, 1).y(), 1e-12, "超上限与10000曲线一致");
        near(infRadius.effectiveVerticalRadius(), 10000.0, 1e-10, "+Inf radius 夹到10000");
        RoadCurve negativeR = RoadCurve.between(a, b, 0, 0, 0, -20, 0, 10);
        RoadCurve nanR = RoadCurve.between(a, b, 0, 0, 0, Double.NaN, 0, 10);
        near(negativeR.effectiveVerticalRadius(), rAuto, 1e-9, "负 radius 夹到0=自动");
        near(nanR.effectiveVerticalRadius(), rAuto, 1e-9, "NaN radius 当0=自动");
        near(nanR.point(0.3, 1).y(), auto.point(0.3, 1).y(), 1e-12, "NaN radius 同自动");

        // 等高、同坡度但未闭合：自动也有曲率尺度，配置半径同样在端点体现 1/R。
        RoadCurve equalGrade = RoadCurve.between(new Vec3(0, 0, 0), new Vec3(0, 5, 100),
                0, 0, 0, 1000, 0, 0);
        near(equalGrade.effectiveVerticalRadius(), 1000.0, 1e-9, "同坡高差缺口也采用配置半径");
        relative(Math.abs(equalGrade.verticalCurvatureAt(0)), 0.001, 1e-9, "同坡缺口端点曲率1/R");
        near(equalGrade.gradePercentAt(0), 0.0, 1e-9, "同坡缺口端点坡度仍为0%");
        near(equalGrade.gradePercentAt(1), 0.0, 1e-9, "同坡缺口终点坡度仍为0%");
        truth(equalGrade.verticalCurvatureAt(0) > 0.0, "高于直坡缺口取正弯曲符号");
        RoadCurve equalGradeGentle = RoadCurve.between(new Vec3(0, 0, 0), new Vec3(0, 5, 100),
                0, 0, 0, 5000, 0, 0);
        truth(Math.abs(equalGrade.point(0.25, 0).y() - equalGradeGentle.point(0.25, 0).y()) > 1e-6,
                "同坡缺口下半径同样改变线形");

        // 各种相容（平均坡度落在两端坡度之间）的纵断面，自动和所有配置半径都应留在输入坡度范围内。
        double[][] pairs = {{-30, -10}, {-30, 0}, {-30, 30}, {-15, 5}, {0, 10}, {0, 30},
                {10, 0}, {29, -29}, {30, 30}, {-30, -30}, {25, -10}};
        double[] radii = {0, 0.5, 1, 50, 250, 300, 1000, 5000, 10000};
        for (double[] pair : pairs) {
            double g0 = pair[0], g1 = pair[1];
            double dy = 100.0 * (g0 + g1) * 0.5 / 100.0;
            Vec3 end = new Vec3(0, dy, 100);
            for (double r : radii) {
                RoadCurve c = RoadCurve.between(a, end, 0, 0, 8, r, g0, g1);
                near(c.gradePercentAt(0), g0, 1e-8, "相容坡度端点 g0=" + g0 + " r=" + r);
                near(c.gradePercentAt(1), g1, 1e-8, "相容坡度端点 g1=" + g1 + " r=" + r);
                near(c.point(0, 0).y(), 0.0, 1e-12, "相容高程起点");
                near(c.point(1, 0).y(), dy, 1e-8, "相容高程终点");
                for (int i = 0; i <= 200; i++) {
                    double t = i / 200.0;
                    double actual = c.gradePercentAt(t);
                    truth(actual >= Math.min(g0, g1) - 1e-6 && actual <= Math.max(g0, g1) + 1e-6,
                            "相容纵断面沿程不越过两端坡度：g=" + g0 + "→" + g1 + " r=" + r
                                    + " t=" + t + " actual=" + actual);
                }
            }
        }

        // 不闭合高差或极短段不做“必须 30% 内”的物理不可能承诺，但必须全程有限。
        Vec3[] ends = {new Vec3(0, 0, 100), new Vec3(0, 100, 100), new Vec3(0, -80, 100)};
        for (Vec3 end : ends) {
            for (double r : new double[]{0, 1, 100, 10000}) {
                for (double g0 : new double[]{-30, 0, 30}) {
                    for (double g1 : new double[]{-30, 15, 30}) {
                        RoadCurve c = RoadCurve.between(a, end, 3, 15, 15, r, g0, g1);
                        finitePoint(c.point(0.1, -3), "不闭合纵断面 t=.1");
                        finitePoint(c.point(0.5, 3), "不闭合纵断面 t=.5");
                        finitePoint(c.point(0.9, 0), "不闭合纵断面 t=.9");
                        truth(Double.isFinite(c.gradePercentAt(0.25))
                                && Double.isFinite(c.verticalCurvatureAt(0.75)), "不闭合纵断面曲率/坡度有限");
                    }
                }
            }
        }
        RoadCurve horizontalNoTurn = RoadCurve.between(a, new Vec3(0, 0, 100), 0, 0, 0, 10000, 0, 0);
        truth(Double.isInfinite(horizontalNoTurn.effectiveVerticalRadius()), "零坡直线不需要纵曲线半径");
        for (double t : new double[]{0, 0.25, 0.5, 0.75, 1}) {
            near(horizontalNoTurn.verticalCurvatureAt(t), 0.0, 1e-14, "零坡直线竖向零曲率");
            near(horizontalNoTurn.gradePercentAt(t), 0.0, 1e-12, "零坡直线沿程零坡度");
            near(horizontalNoTurn.point(t, 0).y(), 0.0, 1e-12, "零坡直线等高");
        }
    }

    private static void testArcLengthAndReverse() {
        Vec3 a = new Vec3(0, 0, 0), b = new Vec3(-10, 0, 10);
        RoadCurve curved = RoadCurve.between(a, b, 0, 6, 12, 0, 0, 0);
        double L = curved.length();
        int pieces = 6000;
        Vec3 prev = curved.point(0, 0);
        double poly = 0.0;
        for (int i = 1; i <= pieces; i++) {
            Vec3 p = curved.point(i / (double) pieces, 0);
            poly += Math.hypot(p.x() - prev.x(), p.z() - prev.z());
            prev = p;
        }
        truth(poly <= L + 1e-8 * L, "内接折线水平长不超过真弧长（容差内）");
        relative(poly, L, 2e-6, "弧长表与 6000 段独立折线积分一致");
        for (int q = 0; q < 4; q++) {
            double lo = q * 0.25, hi = (q + 1) * 0.25;
            double seg = 0.0;
            Vec3 p = curved.point(lo, 0);
            int n = 200;
            for (int i = 1; i <= n; i++) {
                Vec3 nx = curved.point(lo + (hi - lo) * i / n, 0);
                seg += Math.hypot(nx.x() - p.x(), nx.z() - p.z());
                p = nx;
            }
            relative(seg, L * 0.25, 2e-4, "t 四等分对应水平弧长四等分 q=" + q);
        }
        Vec3 p0 = curved.point(0, 0), p1 = curved.point(1, 0);
        near(p0.x(), a.x(), 1e-11, "point(0,0)=from.x"); near(p0.y(), a.y(), 1e-12, "point(0,0)=from.y");
        near(p0.z(), a.z(), 1e-11, "point(0,0)=from.z");
        near(p1.x(), b.x(), 1e-11, "point(1,0)=to.x"); near(p1.y(), b.y(), 1e-12, "point(1,0)=to.y");
        near(p1.z(), b.z(), 1e-11, "point(1,0)=to.z");
        Vec3 before = curved.point(-0.4, 2), at0 = curved.point(0, 2);
        near(before.x(), at0.x(), 0.0, "t<0 夹到起点 x"); near(before.y(), at0.y(), 0.0, "t<0 夹到起点 y");
        Vec3 after = curved.point(1.7, 2), at1 = curved.point(1, 2);
        near(after.x(), at1.x(), 0.0, "t>1 夹到终点 x"); near(after.y(), at1.y(), 0.0, "t>1 夹到终点 y");
        Vec3 nanT = curved.point(Double.NaN, 2);
        near(nanT.x(), at0.x(), 0.0, "NaN t 当0 x"); near(nanT.z(), at0.z(), 0.0, "NaN t 当0 z");
        Vec3 nanR = curved.point(0.5, Double.NaN);
        near(nanR.y(), curved.point(0.5, 0).y(), 0.0, "NaN right 当0");
        finitePoint(curved.point(0.5, Double.POSITIVE_INFINITY), "Inf right 被忽略后有限");

        // 含超高、自动/配置纵曲线半径与不对称坡度，正反两条线必须逐点同一路面。
        Vec3 va = new Vec3(0, 8, 0), vb = new Vec3(-10, 8, 10);
        for (double radius : new double[]{0, 1000}) {
            RoadCurve forward = RoadCurve.between(va, vb, 0, 6, 12.0, radius, 10, -10);
            RoadCurve reverse = RoadCurve.between(vb, va, 6, 0, 12.0, radius, -10, 10);
            near(forward.length(), reverse.length(), 1e-9, "正反向水平弧长相同 r=" + radius);
            near(forward.effectiveVerticalRadius(), reverse.effectiveVerticalRadius(), 1e-7,
                    "正反向有效纵曲线半径相同 r=" + radius);
            for (double t : new double[]{0, 0.07, 0.25, 0.5, 0.73, 0.91, 1}) {
                for (double right : new double[]{-4, 0, 2.5}) {
                    Vec3 f = forward.point(t, right);
                    Vec3 r = reverse.point(1.0 - t, -right);
                    near(r.x(), f.x(), 2e-6, "逆反对称 x r=" + radius + " t=" + t + " right=" + right);
                    near(r.y(), f.y(), 2e-6, "逆反对称 y（外侧不翻转成内侧）r=" + radius + " t=" + t);
                    near(r.z(), f.z(), 2e-6, "逆反对称 z r=" + radius + " t=" + t + " right=" + right);
                }
            }
            near(reverse.curvatureAt(0.3), -forward.curvatureAt(0.7), 1e-8, "反向平面曲率反号");
            near(reverse.bankDegreesAt(0.3), forward.bankDegreesAt(0.7), 1e-8, "反向超高角沿同一物理断面");
        }

        // 垂直弦、恰好垂直的节点方向：稳定破平局后逆向仍是同一条 S 曲线。
        RoadCurve arch = RoadCurve.between(new Vec3(0, 0, 0), new Vec3(0, 0, 20), 18, 18, 10, 0, 0, 0);
        RoadCurve archBack = RoadCurve.between(new Vec3(0, 0, 20), new Vec3(0, 0, 0), 18, 18, 10, 0, 0, 0);
        near(arch.length(), archBack.length(), 1e-10, "S 弯逆向同长");
        for (double t : new double[]{0, 0.2, 0.4, 0.6, 0.8, 1}) {
            for (double right : new double[]{-3, 0, 2}) {
                Vec3 f = arch.point(t, right), r = archBack.point(1 - t, -right);
                near(r.x(), f.x(), 2e-6, "S 弯逆反对称 x");
                near(r.y(), f.y(), 2e-6, "S 弯逆反对称 y");
                near(r.z(), f.z(), 2e-6, "S 弯逆反对称 z");
            }
        }
    }

    private static void testCombinatorialDirectionsAndRobustness() {
        double[][] chords = {{12, 0}, {-8, 11}, {0, 9}, {5, -13}, {-7, -4}};
        Vec3 origin = new Vec3(2.5, 4.0, -3.5);
        int curves = 0;
        for (double[] chord : chords) {
            double c = Math.hypot(chord[0], chord[1]);
            Vec3 target = new Vec3(origin.x() + chord[0], 5.5, origin.z() + chord[1]);
            for (int dirA = 0; dirA < 24; dirA++) {
                Vec3 axisA = RoadCurve.direction(dirA);
                for (int dirB = 0; dirB < 24; dirB++) {
                    Vec3 axisB = RoadCurve.direction(dirB);
                    RoadCurve curve = RoadCurve.between(origin, target, dirA, dirB, 8, 0, 5, -7);
                    curves++;
                    double len = curve.length();
                    truth(Double.isFinite(len) && len >= c - 1e-7, "任意两端方向水平长有限且不小于弦长");
                    double err = Math.abs(len - c);
                    if (dirA == dirB) {
                        // 同轴端点即使输入相反的正方向，也选朝向弦的那一侧；S 弯弧长不应远超弦长。
                        truth(len <= c * 1.35, "同轴两端不画回头大环 len=" + len + " c=" + c);
                    }
                    near(curve.curvatureAt(0), curve.curvatureAt(0), 0.0, "曲率非 NaN");
                    Vec3 start = curve.point(0, 0);
                    Vec3 nearStart = curve.point(1e-4, 0);
                    double sdx = nearStart.x() - start.x(), sdz = nearStart.z() - start.z();
                    double sl = Math.hypot(sdx, sdz);
                    truth(sl > 0, "起点附近位移非退化");
                    truth(Math.abs((sdx * axisA.x() + sdz * axisA.z()) / sl) > 0.999,
                            "起点切向匹配 dirA 轴线 dirs=" + dirA + "/" + dirB);
                    Vec3 end = curve.point(1, 0);
                    Vec3 nearEnd = curve.point(1 - 1e-4, 0);
                    double edx = end.x() - nearEnd.x(), edz = end.z() - nearEnd.z();
                    double el = Math.hypot(edx, edz);
                    truth(el > 0, "终点附近位移非退化");
                    truth(Math.abs((edx * axisB.x() + edz * axisB.z()) / el) > 0.999,
                            "终点切向匹配 dirB 轴线 dirs=" + dirA + "/" + dirB);
                    double prevProjection = -Double.MAX_VALUE;
                    for (int i = 0; i <= 160; i++) {
                        Vec3 p = curve.point(i / 160.0, 0);
                        truth(Double.isFinite(p.x()) && Double.isFinite(p.y()) && Double.isFinite(p.z()),
                                "组合曲线点有限");
                        double projection = (p.x() * chord[0] + p.z() * chord[1]) / c;
                        truth(projection >= prevProjection - 1e-8,
                                "沿弦向投影单调，行进不回头 dirs=" + dirA + "/" + dirB + " i=" + i);
                        prevProjection = projection;
                    }
                    Vec3 wide = curve.point(0.5, 4);
                    truth(Double.isFinite(wide.x()) && Double.isFinite(wide.y()) && Double.isFinite(wide.z()),
                            "组合曲线带横向偏移点有限");
                }
            }
        }
        truth(curves == 24 * 24 * chords.length, "覆盖所有方向组合");

        Vec3 same = new Vec3(3, 4, 5);
        RoadCurve zero = RoadCurve.between(same, same, 0, 12, 15, 10000, 30, -30);
        near(zero.length(), 0.0, 0.0, "重合端点零水平长");
        for (double t : new double[]{-1, 0, 0.3, 1, 2, Double.NaN}) {
            for (double r : new double[]{-5, 0, 2, Double.NaN}) {
                finitePoint(zero.point(t, r), "零长退化点有限 t=" + t + " r=" + r);
            }
        }
        Vec3 zeroLateral = zero.point(0.5, 2);
        near(zeroLateral.x(), 1.0, 1e-12, "零长回退 dir0：右侧+2 是 -X");
        near(zeroLateral.y(), 4.0, 1e-12, "零长横向点 y=端点");
        near(zeroLateral.z(), 5.0, 1e-12, "零长横向点 z=端点");
        near(zero.bankDegreesAt(0.5), 0.0, 0.0, "退化不产生超高");
        near(zero.curvatureAt(0.5), 0.0, 0.0, "退化平面曲率为0");
        near(zero.verticalCurvatureAt(0.5), 0.0, 0.0, "退化竖向曲率为0");

        RoadCurve micro = RoadCurve.between(new Vec3(0, 0, 0), new Vec3(4e-7, 3, 3e-7),
                0, 12, 15, 10000, 30, -30);
        truth(micro.length() < 1e-6 && micro.length() > 0, "小于1e-6格弦长进入退化保护");
        for (double t : new double[]{0, 0.25, 0.5, 1}) finitePoint(micro.point(t, 3), "亚微格短段点有限");

        RoadCurve tinyNormal = RoadCurve.between(new Vec3(0, 0, 0), new Vec3(0, 1.0e-5, 1.0e-5),
                1, 13, 15, 10000, 30, -30);
        truth(tinyNormal.length() > 0 && tinyNormal.length() < 1e-4, "刚好高于阈值的极短正常曲线");
        truth(Double.isFinite(tinyNormal.effectiveVerticalRadius()) && tinyNormal.effectiveVerticalRadius() > 0,
                "极短正常曲线有效半径正且有限");
        for (double t : new double[]{0, 0.1, 0.5, 0.9, 1}) {
            finitePoint(tinyNormal.point(t, -2), "极短正常曲线点有限");
            truth(Double.isFinite(tinyNormal.gradePercentAt(t)) && Double.isFinite(tinyNormal.curvatureAt(t))
                    && Double.isFinite(tinyNormal.bankDegreesAt(t)), "极短正常曲线坡度/曲率/超高有限");
        }

        RoadCurve huge = RoadCurve.between(new Vec3(30000000, 64, 30000000),
                new Vec3(-30000000, 65, -30000000), 5, 17, 15, 0, -30, 30);
        truth(Double.isFinite(huge.length()) && huge.length() > 8.0e7, "大世界坐标长曲线长度有限");
        for (double t : new double[]{0, 0.25, 0.5, 0.75, 1}) {
            finitePoint(huge.point(t, 4), "大世界坐标点有限");
            truth(Double.isFinite(huge.gradePercentAt(t)) && Double.isFinite(huge.curvatureAt(t)),
                    "大世界坐标坡度/曲率有限");
        }
        RoadCurve weirdInputs = RoadCurve.between(
                new Vec3(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY),
                new Vec3(Double.NEGATIVE_INFINITY, Double.NaN, Double.POSITIVE_INFINITY),
                0, 6, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                Double.NaN, Double.POSITIVE_INFINITY);
        finitePoint(weirdInputs.point(0.3, 2), "NaN/Inf 坐标与参数也被夹成有限结果");
        truth(Double.isFinite(weirdInputs.length()), "非有限输入长度有限");
    }

    private static void finitePoint(Vec3 p, String message) {
        assertions++;
        if (!Double.isFinite(p.x()) || !Double.isFinite(p.y()) || !Double.isFinite(p.z())) {
            throw new AssertionError(message + " → 非有限点 " + p);
        }
    }

    private static void nearInt(int actual, int expected, String message) {
        assertions++;
        if (actual != expected) throw new AssertionError(message + " actual=" + actual + " expected=" + expected);
    }

    private static void near(double actual, double expected, double tolerance, String message) {
        assertions++;
        if (!(Math.abs(actual - expected) <= tolerance)) {
            throw new AssertionError(message + " actual=" + actual + " expected=" + expected + " tol=" + tolerance);
        }
    }

    private static void relative(double actual, double expected, double rel, String message) {
        assertions++;
        double tolerance = Math.abs(expected) * rel;
        if (!(Math.abs(actual - expected) <= tolerance)) {
            throw new AssertionError(message + " actual=" + actual + " expected=" + expected + " relTol=" + tolerance);
        }
    }

    private static void truth(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
