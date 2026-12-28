package com.hzy.lupai.road;

import net.minecraft.world.phys.Vec3;

/**
  * 两节点之间的可预览道路线形。只依赖 Minecraft 的不可变坐标值类型，不读取世界、不注册任何东西。
  *
  * <p>角度：24 个整步方向，k 增大等于 Minecraft yaw 增大，每步 15°。
  * 水平坐标严格采用 direction(k)=(-sin(k·15°), 0, cos(k·15°))，所以 k=0 朝 +Z，
  * k=6 朝 -X，k=12 朝 -Z，k=18 朝 +X。面向行进方向时右侧向量为
  * (-tangent.z, 0, tangent.x)。</p>
  *
  * <p>平面：两端各取节点轴线与弦向夹角最小的符号，句柄等长为弦长/3 的三次 Bezier。
  * 因而两端切线与所选节点轴线重合，沿弦向的投影严格单调，不会回头或自交；
  * {@link #length()} 是该平面曲线以格为单位的三维无关水平弧长。{@link #point(double, double)}
  * 的 t 是按这段水平弧长的比例，而不是 Bezier 参数。</p>
  *
  * <p>纵断面：按水平桩长 s∈[0,L] 的五次 Hermite 多项式，精确通过 yA/yB 与两端坡度。
 * gradeA/gradeB 是沿原节点 dir 正方向、每前进 1 格水平距离的升高百分比，夹在 [-360,360]；
  * 行进切向与原 dir 相反时自动反号。设 θ=atan(坡度小数)，自动半径 Rauto=L/|θB-θA|；
  * 若两端坡度相同而高度差不闭合，以平均坡度与实际高差的差来计算自动尺度。
  * 配置 radius∈(0,10000] 时，有效半径 Reff=max(radius, Rauto/4)，端点的竖向密切圆曲率
  * 大小恰为 1/Reff（单位：格），即实际用了半径而不是只保存数值。除以 4 的限幅只在半径小到
  * 曲率过高时生效，避免短段发生夸张摆动；θ 不变且高差闭合的直线保持零曲率。</p>
  *
 * <p>超高：bank 是最大外倾角（度），夹在 [-360,360]，负值反向倾斜。实际角度为
  * bank · (|κh(t)|/max|κh|) · sin²(πt)；κh 是平面带符号曲率，正表示向右转。
  * 因此直线为 0，S 弯在拐点回正，两端平滑收到 0；右转时左侧（right&lt;0）为外侧并抬高，
  * 左转时右侧（right&gt;0）为外侧并抬高，中心线高程不变。right 为正沿行进方向右侧，
  * 是水平横向格数；断面高度变化为 -sign(κh)·tan(bankAct(t))·right。</p>
  *
  * <p>退化：水平距离小于 1e-6 格时退化为端点直线，忽略纵横曲线参数但任何 point 都返回有限值；
  * 零长度仍允许沿 dirA 方向取得横向偏移。本类为构造后只读，可用于每帧实时预览。</p>
 */
public final class RoadCurve {
    private static final int SNAP_STEPS = 24;
    private static final int ARC_SEGMENTS = 64;
    private static final double MIN_CHORD = 1.0e-6;
    private static final double GRADE_LIMIT = 360.0;
    private static final double BANK_LIMIT = 360.0;
    private static final double RADIUS_LIMIT = 10000.0;
    private static final double RADIUS_CURVATURE_FACTOR = 4.0;
    private static final double ANGLE_EPS = 1.0e-12;
    private static final double CURVATURE_EPS = 1.0e-12;
    private static final double MAX_COORDINATE = 30_000_000.0;
    // 5 点 Gauss–Legendre，在 [0,1] 上积分长度；每个分段再映射到其小区间。
    private static final double[] GL_X = {
            -0.9061798459386640, -0.5384693101056831, 0.0,
             0.5384693101056831,  0.9061798459386640
    };
    private static final double[] GL_W = {
            0.2369268850561891, 0.4786286704993665, 0.5688888888888889,
            0.4786286704993665, 0.2369268850561891
    };

    public record RailSample(Vec3 pos, double roll) {
        public RailSample {
            if (!Double.isFinite(pos.x) || !Double.isFinite(pos.y) || !Double.isFinite(pos.z) || !Double.isFinite(roll))
                throw new IllegalArgumentException("轨道采样存在无效值");
        }
    }
    public record RailPath(double distance, java.util.List<RailSample> samples) {
        public RailPath {
            samples=java.util.List.copyOf(samples);
            if (!(distance>0 && distance<=4096) || samples.size()<2 || samples.size()>16385)
                throw new IllegalArgumentException("轨道长度或采样数超限");
        }
        // 路段是每格渲染查表的键，不能每次都遍历整条轨道的采样点。
        @Override public int hashCode() {return 31*Double.hashCode(distance)+samples.size();}
        private Vec3 tangent(int i) {
            int a=Math.max(0,i-1), b=Math.min(samples.size()-1,i+1);
            return samples.get(b).pos.subtract(samples.get(a).pos).scale(1.0/(b-a));
        }
        Frame frame(double t,double right,double up) {
            double s=unit(t)*(samples.size()-1);
            int i=Math.min((int)s,samples.size()-2);
            double u=s-i, v=1-u;
            var a=samples.get(i);var b=samples.get(i+1);
            var ta=tangent(i);var tb=tangent(i+1);
            var delta=b.pos.subtract(a.pos);
            var center=a.pos.add(delta.scale(u*u*(3-2*u))).add(ta.scale(u*v*v)).subtract(tb.scale(u*u*v));
            var f=delta.scale(6*u*v).add(ta.scale(v*(1-3*u))).add(tb.scale(u*(3*u-2))).normalize();
            double yaw=Math.atan2(-f.x,f.z),pitch=-Math.atan2(f.y,Math.hypot(f.x,f.z));
            double roll=a.roll*v+b.roll*u;
            var horizontal=new Vec3(-Math.cos(yaw),0,-Math.sin(yaw));
            var r=horizontal.scale(Math.cos(roll)).add(horizontal.cross(f).scale(Math.sin(roll)));
            var normal=r.cross(f);
            // 轨道落在模板底层顶面，沿断面法向扣除一格，而非沿世界 Y 平移。
            return new Frame(center.add(r.scale(right)).add(normal.scale(up-1)),(float)Math.toDegrees(yaw),
                    (float)Math.toDegrees(pitch),(float)Math.toDegrees(roll),f,r,normal);
        }
    }
    private RailPath rail;
    boolean extendA,extendB;
    boolean gridAligned = true;

    /** 旧路段沿用格缝中线，避免重载后模型与已写入的承载格错位。 */
    public double deckOffset(int width) {
        return gridAligned && rail == null && (width & 1) == 0 ? -.5 : 0;
    }
    public static RoadCurve follow(RailPath path) {
        Vec3 a=path.samples.get(0).pos,b=path.samples.get(path.samples.size()-1).pos;
        var curve=new RoadCurve(true,a.x,a.z,b.x-a.x,b.z-a.z,a.y,b.y,0,1,0,0,0,0,0,0);
        curve.rail=path;
        return curve;
    }
    private final boolean degenerate;
    private final double x0, z0, dx, dz, y0, y1;
    // 正常曲线：h1=C1-P0=d*mA，h2=C2-P0=Δ-d*mB；退化时 h1 存放回退前向单位矢量。
    private final double h1x, h1z, h2x, h2z;
    private final double[] cumulativeArc;
    private final double length;
    private final double bankLimitDeg;
    private final double maxAbsCurvature;
    private final double startGrade, endGrade; // 已按行进方向转号的小数坡度
    private final double requestedRadius;
    private double effectiveVerticalRadius;
    // 高程(t)=y0+v0*t+q2*t^2+q3*t^3+q4*t^4+q5*t^5，t=s/L 是水平弧长比例。
    private final double v0;
    private double q2, q3, q4, q5;

    private RoadCurve(boolean degenerate, double x0, double z0, double dx, double dz,
                      double y0, double y1, double h1x, double h1z, double h2x, double h2z,
                      double bankLimitDeg, double requestedRadius, double startGrade, double endGrade) {
        this.degenerate = degenerate;
        this.x0 = x0;
        this.z0 = z0;
        this.dx = dx;
        this.dz = dz;
        this.y0 = y0;
        this.y1 = y1;
        this.h1x = h1x;
        this.h1z = h1z;
        this.h2x = h2x;
        this.h2z = h2z;
        this.bankLimitDeg = bankLimitDeg;
        this.requestedRadius = requestedRadius;
        this.startGrade = startGrade;
        this.endGrade = endGrade;

        if (degenerate) {
            this.cumulativeArc = null;
            this.length = Math.hypot(dx, dz);
            this.maxAbsCurvature = 0.0;
            this.v0 = 0.0;
            this.q2 = this.q3 = this.q4 = this.q5 = 0.0;
            this.effectiveVerticalRadius = requestedRadius > 0.0
                    ? requestedRadius : Double.POSITIVE_INFINITY;
            return;
        }

        double[] arc = new double[ARC_SEGMENTS + 1];
        for (int i = 0; i < ARC_SEGMENTS; i++) {
            double a = i / (double) ARC_SEGMENTS;
            double b = (i + 1) / (double) ARC_SEGMENTS;
            arc[i + 1] = arc[i] + integrateSpeed(a, b);
        }
        this.cumulativeArc = arc;
        this.length = arc[ARC_SEGMENTS];
        this.v0 = length * startGrade;
        this.maxAbsCurvature = scanMaxAbsCurvature();
        buildVerticalPolynomial();
    }

    /** MC 视角 yaw 吸附到 24 个 15° 方向之一；NaN/无穷返回 0。 */
    public static int snap(float yaw) {
        if (!Float.isFinite(yaw)) return 0;
        double wrapped = yaw % 360.0;
        long step = Math.round(wrapped / 15.0);
        return (int) Math.floorMod(step, (long) SNAP_STEPS);
    }

    /** 节点前进方向单位矢量：yaw=0 朝 +Z，yaw=90° 朝 -X。dir 自动折回 0..23。 */
    public static Vec3 direction(int dir) {
        double angle = Math.toRadians(Math.floorMod(dir, SNAP_STEPS) * 15.0);
        return new Vec3(-Math.sin(angle), 0.0, Math.cos(angle));
    }

    /**
      * 构造从 from 驶向 to 的道路线形。dirA/dirB 是两个节点各自的正方向（0..23），
      * 本方法自动决定行进方向与它们同向或反向，同时据此处理 gradeA/gradeB 的符号。
      * bank 单位为度，radius 单位为格，gradeA/gradeB 单位为百分比。
     */
    public static RoadCurve between(Vec3 from, Vec3 to, int dirA, int dirB, double bank,
                                    double radius, double gradeA, double gradeB) {
        if (from == null || to == null) throw new NullPointerException("from/to");
        double xA = coordinate(from.x()), yA = coordinate(from.y()), zA = coordinate(from.z());
        double xB = coordinate(to.x()), yB = coordinate(to.y()), zB = coordinate(to.z());
        double dx = xB - xA, dz = zB - zA;
        double chord = Math.hypot(dx, dz);
        int a = Math.floorMod(dirA, SNAP_STEPS);
        int b = Math.floorMod(dirB, SNAP_STEPS);
        double bankMax = clampInput(bank, -BANK_LIMIT, BANK_LIMIT);
        double requestedR = clampInput(radius, 0.0, RADIUS_LIMIT);
        double ga = clampInput(gradeA, -GRADE_LIMIT, GRADE_LIMIT) / 100.0;
        double gb = clampInput(gradeB, -GRADE_LIMIT, GRADE_LIMIT) / 100.0;

        if (chord < MIN_CHORD) {
            Vec3 axis = direction(a);
            double fx = axis.x(), fz = axis.z();
            if (chord > 0.0) {
                int sign = tangentSign(fx, fz, dx / chord, dz / chord);
                fx *= sign;
                fz *= sign;
            }
            return new RoadCurve(true, xA, zA, dx, dz, yA, yB, fx, fz, 0.0, 0.0,
                    bankMax, requestedR, 0.0, 0.0);
        }

        double ux = dx / chord, uz = dz / chord;
        Vec3 axisA = direction(a), axisB = direction(b);
        int signA = tangentSign(axisA.x(), axisA.z(), ux, uz);
        int signB = tangentSign(axisB.x(), axisB.z(), ux, uz);
        double mAx = signA * axisA.x(), mAz = signA * axisA.z();
        double mBx = signB * axisB.x(), mBz = signB * axisB.z();
        double handle = chord / 3.0;
        // C1-P0 和 C2-P0，相对起点保存以降低大世界坐标下的消减误差。
        double h1x = handle * mAx, h1z = handle * mAz;
        double h2x = dx - handle * mBx, h2z = dz - handle * mBz;
        return new RoadCurve(false, xA, zA, dx, dz, yA, yB, h1x, h1z, h2x, h2z,
                bankMax, requestedR, signA * ga, signB * gb);
    }

    /** 水平曲线总弧长，单位格（不含高程差）。 */
    public double length() {
        return rail==null?length:rail.distance;
    }

    /**
      * 取路面点。t∈[0,1] 是水平弧长比例（超出则夹到端点，NaN 视为 0）；
      * right 是沿行进方向右侧的水平横向格数，负值在左侧。返回值有限，外倾角已计入 y。
     */
    public Vec3 point(double t, double right) {
        if(rail!=null)return rail.frame(t,right,0).position();
        double tt = unit(t);
        double r = Double.isFinite(right) ? right : 0.0;
        if (degenerate) {
            double fx = h1x, fz = h1z;
            // rightDir=(-fz, fx)
            return new Vec3(x0 + dx * tt - r * fz, y0 + (y1 - y0) * tt, z0 + dz * tt + r * fx);
        }
        double u = parameterAtFraction(tt);
        double x = evalX(u), z = evalZ(u);
        double vx = derivX(u), vz = derivZ(u);
        double speed = Math.hypot(vx, vz);
        double centerY = stationElevation(tt);
        if (!(speed > 0.0)) return new Vec3(x, centerY, z);
        double tx = vx / speed, tz = vz / speed;
        double kappa = signedCurvatureAtU(u);
        double activeBank = effectiveBankDeg(tt, kappa);
        double crossSlope = 0.0;
        if (activeBank > 0.0 && kappa != 0.0) {
            crossSlope = -Math.signum(kappa) * Math.tan(Math.toRadians(activeBank));
        }
        // 右侧水平单位向量 R=(-tz, 0, tx)；正曲率是右转，右侧为内侧故正 right 降低。
        return new Vec3(x - r * tz, centerY + r * crossSlope, z + r * tx);
    }

    /**
      * 沿线局部坐标系，供 OBJ 道路构件自动贴合弯坡/超高：
      * position 为世界坐标（含横向偏移 right 与竖向偏移 up）；
      * yawDeg/pitchDeg/rollDeg 可直接给模型旋转；forward/right/up 为单位方向向量。
     */
    public record Frame(Vec3 position, float yawDeg, float pitchDeg, float rollDeg,
                        Vec3 forward, Vec3 right, Vec3 up) {
    }

    public Frame frame(double t, double right, double up) {
        if(rail!=null)return rail.frame(t,right,up);
        double tt = unit(t), param = degenerate ? 0 : parameterAtFraction(tt);
        double vx = degenerate ? h1x : derivX(param), vz = degenerate ? h1z : derivZ(param);
        double yaw = Math.atan2(-vx, vz), pitch = -Math.atan(gradePercentAt(tt) / 100);
        double k = degenerate ? 0 : signedCurvatureAtU(param);
        double roll = -Math.signum(k) * Math.toRadians(effectiveBankDeg(tt, k));
        Vec3 lateral = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3 f = new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        Vec3 r = lateral.scale(Math.cos(roll)).add(lateral.cross(f).scale(Math.sin(roll)));
        Vec3 u = r.cross(f);
        Vec3 center = degenerate
                ? new Vec3(x0 + dx * tt, y0 + (y1 - y0) * tt, z0 + dz * tt)
                : new Vec3(evalX(param), stationElevation(tt), evalZ(param));
        Vec3 p = center.add(r.scale(right)).add(u.scale(up));
        return new Frame(p, (float) Math.toDegrees(yaw), (float) Math.toDegrees(pitch),
                (float) Math.toDegrees(roll), f, r, u);
    }

    /** 平面带符号曲率，单位 1/格。正值为向右转（从 +Z 转向 -X 的一侧）。 */
    public double curvatureAt(double t) {
        if (degenerate) return 0.0;
        double tt = unit(t);
        return signedCurvatureAtU(parameterAtFraction(tt));
    }

    /** 当前断面实际采用的超高角（度），带符号且绝对值不超过输入上限 [-360,360]。 */
    public double bankDegreesAt(double t) {
        if(rail!=null)return rail.frame(t,0,1).rollDeg();
        if (degenerate) return 0.0;
        double tt = unit(t);
        double kappa = signedCurvatureAtU(parameterAtFraction(tt));
        return effectiveBankDeg(tt, kappa);
    }

    /** 沿行进方向的当前纵坡（百分比，升高为正；相对于水平弧长）。 */
    public double gradePercentAt(double t) {
        if(rail!=null){var f=rail.frame(t,0,1).forward();return 100*f.y/Math.max(1e-9,Math.hypot(f.x,f.z));}
        double tt = unit(t);
        if (degenerate) {
            if (!(length > 0.0)) return 0.0;
            double g = ((y1 - y0) / length) * 100.0;
            return Double.isFinite(g) ? g : 0.0;
        }
        return gradeDimensionlessAt(tt) * 100.0;
    }

    /** 沿行进方向的带符号竖向曲率，单位 1/格；坡度上升（dθ/ds&gt;0）为正。 */
    public double verticalCurvatureAt(double t) {
        if (degenerate) return 0.0;
        double u = unit(t);
        double p = gradeDimensionlessAt(u);
        double u2 = u * u;
        double duu = 2.0 * q2 + 6.0 * q3 * u + 12.0 * q4 * u2 + 20.0 * q5 * u2 * u;
        double denom = Math.pow(1.0 + p * p, 1.5);
        double k = (duu / (length * length)) / denom;
        return Double.isFinite(k) ? k : 0.0;
    }

    /**
      * 当前纵断面的有效曲率半径（格）：自动模式为自动值，配置模式为限幅后的实际值。
      * 等于端点竖向密切圆半径；无曲率需求（直线/退化零长）时为 +Infinity。
     */
    public double effectiveVerticalRadius() {
        return effectiveVerticalRadius;
    }

    /** 调用方配置的半径（已夹到 [0,10000]），0 仍表示自动。 */
    public double requestedVerticalRadius() {
        return requestedRadius;
    }

    // 纵断面：五次 Hermite，端点位置/坡度/曲率均实际参与

    private void buildVerticalPolynomial() {
        double dy = y1 - y0;
        double theta0 = Math.atan(startGrade), theta1 = Math.atan(endGrade);
        double dTheta = theta1 - theta0;
        double turnSign = 0.0, kRef = 0.0;
        if (Math.abs(dTheta) > ANGLE_EPS) {
            turnSign = Math.signum(dTheta);
            kRef = Math.abs(dTheta) / length; // 平均每格水平距离转角
        } else {
            // 同坡但两端高差与直坡不闭合：曲率方向由缺口决定，尺度为缺口坡度/长度。
            double avgGrade = 0.5 * (startGrade + endGrade);
            double gap = dy / length - avgGrade;
            if (Math.abs(gap) > ANGLE_EPS) {
                turnSign = Math.signum(gap);
                kRef = Math.abs(gap) / length;
            }
        }

        double a0 = 0.0, a1 = 0.0;
        this.effectiveVerticalRadius = Double.POSITIVE_INFINITY;
        if (kRef > 0.0 && Double.isFinite(kRef)) {
            double autoRadius = 1.0 / kRef;
            if (Double.isFinite(autoRadius) && autoRadius > 0.0) {
                double rEff = requestedRadius > 0.0
                        ? Math.max(requestedRadius, autoRadius / RADIUS_CURVATURE_FACTOR)
                        : autoRadius;
                double signedCurvature = turnSign / rEff;
                // 精确竖向密切圆半径条件：κ=y_ss/(1+y_s^2)^(3/2)=±1/Reff；
                // a0/a1 是转成以 u=s/L 为变量的二阶导。
                a0 = length * length * signedCurvature
                         * Math.pow(1.0 + startGrade * startGrade, 1.5);
                a1 = length * length * signedCurvature
                         * Math.pow(1.0 + endGrade * endGrade, 1.5);
                this.effectiveVerticalRadius = rEff;
            }
        }

        double v1 = length * endGrade;
        q2 = 0.5 * a0;
        double rhs1 = dy - v0 - q2;
        double rhs2 = v1 - v0 - a0;
        double rhs3 = a1 - a0;
        // 五次 Hermite 余下三项的系数（由 u=1 处的 y、y_u、y_uu 联立解出）。
        q3 = 10.0 * rhs1 - 4.0 * rhs2 + 0.5 * rhs3;
        q4 = -15.0 * rhs1 + 7.0 * rhs2 - rhs3;
        q5 = 6.0 * rhs1 - 3.0 * rhs2 + 0.5 * rhs3;
    }

    private double stationElevation(double t) {
        if (t <= 0.0) return y0;
        if (t >= 1.0) return y1;
        return y0 + ((((q5 * t + q4) * t + q3) * t + q2) * t + v0) * t;
    }

    private double gradeDimensionlessAt(double t) {
        double u = unit(t);
        double u2 = u * u;
        double du = v0 + 2.0 * q2 * u + 3.0 * q3 * u2
                + 4.0 * q4 * u2 * u + 5.0 * q5 * u2 * u2;
        return du / length;
    }

    // 超高：曲率分布 × 平滑端包络

    private double effectiveBankDeg(double t, double kappa) {
        if (degenerate || Math.abs(bankLimitDeg) <= 0.0 || maxAbsCurvature <= CURVATURE_EPS) return 0.0;
        if (t <= 0.0 || t >= 1.0 || kappa == 0.0) return 0.0;
        double share = Math.min(1.0, Math.abs(kappa) / maxAbsCurvature);
        double s = Math.sin(Math.PI * t);
        double mag = Math.abs(bankLimitDeg);
        double angle = mag * share * s * s;
        double clamped = Math.max(0.0, Math.min(mag, angle));
        return Math.copySign(clamped, bankLimitDeg);
    }

    // 平面三次 Bezier、弧长表和弧长反算

    private double evalX(double u) {
        double om = 1.0 - u;
        return x0 + 3.0 * om * om * u * h1x + 3.0 * om * u * u * h2x + u * u * u * dx;
    }

    private double evalZ(double u) {
        double om = 1.0 - u;
        return z0 + 3.0 * om * om * u * h1z + 3.0 * om * u * u * h2z + u * u * u * dz;
    }

    private double derivX(double u) {
        double om = 1.0 - u;
        double v1x = h2x - h1x, v2x = dx - h2x;
        return 3.0 * (om * om * h1x + 2.0 * om * u * v1x + u * u * v2x);
    }

    private double derivZ(double u) {
        double om = 1.0 - u;
        double v1z = h2z - h1z, v2z = dz - h2z;
        return 3.0 * (om * om * h1z + 2.0 * om * u * v1z + u * u * v2z);
    }

    private double secondDerivX(double u) {
        double om = 1.0 - u;
        double v1x = h2x - h1x, v2x = dx - h2x;
        return 6.0 * (om * (v1x - h1x) + u * (v2x - v1x));
    }

    private double secondDerivZ(double u) {
        double om = 1.0 - u;
        double v1z = h2z - h1z, v2z = dz - h2z;
        return 6.0 * (om * (v1z - h1z) + u * (v2z - v1z));
    }

    private double speedAt(double u) {
        return Math.hypot(derivX(u), derivZ(u));
    }

    private double integrateSpeed(double a, double b) {
        double mid = 0.5 * (a + b), half = 0.5 * (b - a);
        double sum = 0.0;
        for (int i = 0; i < GL_X.length; i++) {
            sum += GL_W[i] * speedAt(mid + half * GL_X[i]);
        }
        return half * sum;
    }

    private double scanMaxAbsCurvature() {
        int count = ARC_SEGMENTS * 4;
        double max = 0.0;
        for (int i = 0; i <= count; i++) {
            double k = Math.abs(signedCurvatureAtU(i / (double) count));
            if (Double.isFinite(k) && k > max) max = k;
        }
        return max;
    }

    private double signedCurvatureAtU(double u) {
        double vx = derivX(u), vz = derivZ(u);
        double ax = secondDerivX(u), az = secondDerivZ(u);
        double speed = Math.hypot(vx, vz);
        if (!(speed > 0.0)) return 0.0;
        // κ=(x'z''-z'x'')/|C'|^3；在本坐标约定下正值表示从行进方向向右转。
        double k = (vx * az - vz * ax) / (speed * speed * speed);
        return Double.isFinite(k) ? k : 0.0;
    }

    private double parameterAtFraction(double t) {
        if (t <= 0.0) return 0.0;
        if (t >= 1.0) return 1.0;
        double target = t * length;
        int lo = 0, hi = ARC_SEGMENTS;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (cumulativeArc[mid] <= target) lo = mid; else hi = mid;
        }
        double a = lo / (double) ARC_SEGMENTS;
        double b = (lo + 1) / (double) ARC_SEGMENTS;
        double span = cumulativeArc[lo + 1] - cumulativeArc[lo];
        double wanted = target - cumulativeArc[lo];
        double u = span > 0.0 ? a + (b - a) * (wanted / span) : a;
        if (u > a) {
            // 在所在分段内用 Newton 反算累计弧长，保持预览采样沿弧长匀速。
            for (int i = 0; i < 5; i++) {
                double residual = integrateSpeed(a, u) - wanted;
                double speed = speedAt(u);
                if (!(speed > 0.0) || !Double.isFinite(speed)) break;
                u -= residual / speed;
                if (u < a) u = a; else if (u > b) u = b;
            }
        }
        return u;
    }

    // 输入与坐标边界

    private static double coordinate(double v) {
        if (Double.isNaN(v)) return 0.0;
        if (v > MAX_COORDINATE) return MAX_COORDINATE;
        if (v < -MAX_COORDINATE) return -MAX_COORDINATE;
        return v;
    }

    private static double clampInput(double v, double lo, double hi) {
        if (Double.isNaN(v)) return 0.0;
        return Math.max(lo, Math.min(hi, v));
    }

    private static double unit(double t) {
        if (Double.isNaN(t) || t <= 0.0) return 0.0;
        return t >= 1.0 ? 1.0 : t;
    }

    /** 选节点轴线的正负号，使行进切向与弦向的点积最大；垂直时按有向面积的符号稳定破平局。 */
    private static int tangentSign(double axisX, double axisZ, double chordX, double chordZ) {
        double dot = axisX * chordX + axisZ * chordZ;
        if (Math.abs(dot) > 1.0e-12) return dot > 0.0 ? 1 : -1;
        double cross = axisX * chordZ - axisZ * chordX;
        return cross >= 0.0 ? 1 : -1;
    }
}
