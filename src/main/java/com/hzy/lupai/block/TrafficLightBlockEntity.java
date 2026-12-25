package com.hzy.lupai.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
  * 交通信号杆（红绿灯）方块实体。
  * <p>
  * 杆体完全沿用大路牌模组里那根主杆（半径 {@value #POLE_RADIUS}，从 {@value #POLE_BOTTOM}
  * 到 {@value #POLE_TOP}），加一条从主杆顶上水平伸出的横杆。
  * <p>
  * 横杆怎么算：长度以「格」为单位（{@link #MIN_ARM}~{@link #MAX_ARM}），
  * 每一格都是一个挂载位，可以在那一格里放一个红绿灯模型或一个交通标志模型；
  * 初始状态 {@link #slots} 全空 —— 就是一条光横杆。
  * <p>
  * 横杆形状是锥形：接主杆那头粗（{@value #ARM_RADIUS_ROOT}），末梢细（{@value #ARM_RADIUS_TIP}），
  * 中间线性均匀过渡，另外在接主杆处再套一小段更粗的凸缘（{@value #ARM_COLLAR_RADIUS}）。
 */
public class TrafficLightBlockEntity extends BlockEntity {

    // 几何常量（渲染 / 相机预览共用）

    /** 主杆半径，与大路牌模型实测一致 */
    public static final float POLE_RADIUS = 0.46f;
    /** 主杆底部（本地坐标，方块中心为 0；-1.5 = 埋进地里一截） */
    public static final float POLE_BOTTOM = -1.5f;
    /** 主杆顶部：延长到横杆上方，把横杆根部包住（原来大路牌是 6.5，那里只是牌面下沿） */
    public static final float POLE_TOP = 8.9f;
    /**
      * 横杆轴心高度。
      * <p>
      * 直接取大路牌模型里中间那根横杆的高度：实测 big.obj 中间那根横档
      * 在 Y 8.41 ~ 8.59，中心 8.5。这样红绿灯和路口指路牌挂在同一高度上。
     */
    public static final float ARM_Y = 8.5f;
    /** 横杆根部半径（连接处粗） */
    public static final float ARM_RADIUS_ROOT = 0.20f;
    /** 横杆末端半径（末梢细） */
    public static final float ARM_RADIUS_TIP = 0.15f;
    /**
      * 横杆起始 X（符号为负，渲染里用 -ARM_ROOT_X 取正）：
      * pole.obj 里烘进了一对大路牌同款梯形加强板，从柱心向两侧各伸到 ±0.90。
      * 横杆从 +0.90（背面那块加强板的外端）开始，穿过主杆再往外伸。
     */
    public static final float ARM_ROOT_X = -0.90f;
    /** 第 0 个挂载位的中心：横杆从 -0.22 起，整格对齐后第一格中心在 -1.5 */
    public static final float SLOT_X_BASE = 1.5f;

    /** 横杆长度（格） */
    public static final int MIN_ARM = 1;
    public static final int MAX_ARM = 24;
    public static final int DEFAULT_ARM = 9;

    /** 挂载位类型：红绿灯的四种型号 + 交通标志 */
    public static final int SLOT_EMPTY = 0;
    /** 全部三个灯（圆盘） */
    public static final int SLOT_LIGHT_FULL = 1;
    /** 左转箭头灯 */
    public static final int SLOT_LIGHT_LEFT = 2;
    /** 直行箭头灯 */
    public static final int SLOT_LIGHT_STRAIGHT = 3;
    /** 右转箭头灯 */
    public static final int SLOT_LIGHT_RIGHT = 4;
    /** 交通标志（后续接标志模型库） */
    public static final int SLOT_SIGN = 10;
    /**
      * 灯杆路名牌（宽 2.7 / 高 1 格）。
      * <p>
      * 版面照高速公路指示牌：左侧一个白色方向块（箭头上/下/左/右），右侧两行白字路名（中文 + 拼音英文）。
      * 路名默认自动从路口数据取，也能手动覆盖；方向块可以直接换成海报库里的图片。
     */
    public static final int SLOT_ROADNAME = 11;
    /** 圆形标志（挂在灯杆槽位上，带背部竖杆 + 扣件）：图标下标取 SignFlagLibrary 的圆形标志 */
    public static final int SLOT_ROUND = 12;

    /** 红绿灯灯箱的高度（MTR eyecandy 原模型实测：Y 0 ~ 0.98） */
    public static final float LAMP_HEIGHT = 0.98f;
    /**
      * 灯箱放大倍数（竖式）。
      * <p>
      * 原模型直接放进世界偏小 —— 实测在 NTE 里要放到 2.3 倍才对得上路口尺度，
      * 放大后高约 2.25 格、宽约 0.83 格，横向仍在一个格子里面。
      * <p>
      * 横式灯箱单独再乘 0.8（横过来宽度翻倍，不缩会和相邻挂载位叠在一起），
      * 见 TrafficLightRenderer 里的 scale 计算。
     */
    public static final float LAMP_SCALE = 2.3f;
    /** 模型自身的 Z 中心（原模型 Z -0.110 ~ 0.352），用来把灯箱对到横杆轴心上 */
    public static final float LAMP_MODEL_Z_CENTER = 0.121f;
    /** 灯箱贴在横杆上的 Z 位置：与路牌牌面同一平面（big.obj 的 m_panel 在 Z=0.2） */
    public static final float LAMP_FRONT_Z = 0.20f;

    // 数据

    private int armLength = DEFAULT_ARM;
    private int facing = 0;
    /**
      * 灯箱横放：整排灯位绕灯面法线转 90°（本杆所有灯箱一起变）。
      * <p>
      * 转完是「红在左 → 黄居中 → 绿在右」的横式信号灯，灯罩凹槽、白框、点阵面一起横过来。
     */
    private boolean horizontal = false;
    /** 每个挂载位的类型，长度 = armLength（0 空 / 1 红绿灯 / 2 标志） */
    private int[] slots = new int[0];
    /** 每个槽位的圆形标志图标下标（SignFlagLibrary 的圆形标志，-1=默认第一个） */
    private int[] slotRoundIcon = new int[0];

    // 灯杆路名牌（SLOT_ROADNAME）的内容
    /** 中文路名；空 = 自动从路口数据取 */
    private String roadCn = "";
    /** 拼音/英文路名；空 = 自动取 */
    private String roadEn = "";
    /**
      * 方向块用的图片文件名（海报库 config/lupai/posters/ 里的文件名）。
      * <p>
      * 空 = 自动画箭头（上/下/左/右，按本杆朝向）。换图机制完全沿用海报牌那套：
      * 同一个文件库、同一个选择器、同一份服务端上传与广播，这里只存名字。
     */
    private String dirImage = "";
    /**
      * 路名是手动填的还是自动注入的。
      * <p>
      * 复制工具靠它决定哪个字段要搬：手动数据（玩家自己写的路名）复制到新灯杆，
      * 自动数据（按位置算出来的）不复制，到新位置重新算 —— 否则把 A 路口的路名
      * 原样搬到 B 路口，牌子就写错了。
     */
    private boolean roadManual = false;

    // 编辑界面上次的镜头位姿：下次打开同一个信号杆时直接回到这里
    private boolean camSaved = false;
    private float camX, camY, camZ, camYaw, camPitch;

    public boolean hasPreviewCam() {
        return camSaved;
    }

    /** {x, y, z, yaw, pitch} */
    public float[] previewCam() {
        return new float[]{camX, camY, camZ, camYaw, camPitch};
    }

    public void setPreviewCam(double x, double y, double z, float yaw, float pitch) {
        this.camSaved = true;
        this.camX = (float) x;
        this.camY = (float) y;
        this.camZ = (float) z;
        this.camYaw = yaw;
        this.camPitch = pitch;
        setChanged();
    }

    public TrafficLightBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.TRAFFIC_LIGHT_BE.get(), pos, state);
    }

    private net.minecraft.world.phys.AABB renderBounds;

    /**
      * 渲染包围盒：主杆 + 最长横杆。
      * <p>
      * 横杆朝哪个水平方向由方块朝向决定，这里不分辨方向，四个方向一起扩，
      * 否则横杆伸出去的那一半会一进视锥就被整根剔掉。
     */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        if (renderBounds == null) {
            renderBounds = computeRenderBounds();
        }
        return renderBounds;
    }

    private net.minecraft.world.phys.AABB computeRenderBounds() {
        BlockPos p = getBlockPos();
        double r = MAX_ARM + 2.0;
        return new net.minecraft.world.phys.AABB(
                p.getX() - r, p.getY() + POLE_BOTTOM - 1.0, p.getZ() - r,
                p.getX() + 1.0 + r, p.getY() + POLE_TOP + 3.0, p.getZ() + 1.0 + r);
    }

    // 访问器

    public int getArmLength() {
        return Math.max(MIN_ARM, Math.min(MAX_ARM, armLength));
    }

    public void setArmLength(int len) {
        this.armLength = Math.max(MIN_ARM, Math.min(MAX_ARM, len));
        ensureSlots();
        setChanged();
    }

    // 灯杆路名牌的内容（空串都表示「自动」）

    public String getRoadCn() { return roadCn == null ? "" : roadCn; }

    public void setRoadCn(String s) { this.roadCn = s == null ? "" : s; setChanged(); }

    public String getRoadEn() { return roadEn == null ? "" : roadEn; }

    public void setRoadEn(String s) { this.roadEn = s == null ? "" : s; setChanged(); }

    /** 路名是不是玩家手动填的（复制工具据此决定搬不搬） */
    public boolean isRoadManual() { return roadManual; }

    public void setRoadManual(boolean b) { this.roadManual = b; setChanged(); }

    /** 方向块的自定义图片文件名；空 = 自动画箭头 */
    public String getDirImage() { return dirImage == null ? "" : dirImage; }

    public void setDirImage(String s) { this.dirImage = s == null ? "" : s; setChanged(); }

    /** 朝向以方块状态为准（和路牌一样，/setblock 放的也正确） */
    public int getFacing() {
        if (level != null) {
            BlockState st = getBlockState();
            if (st != null && st.hasProperty(TrafficLightBlock.FACING)) {
                Direction d = st.getValue(TrafficLightBlock.FACING);
                return switch (d) {
                    case EAST -> 1;
                    case SOUTH -> 2;
                    case WEST -> 3;
                    default -> 0;
                };
            }
        }
        return facing;
    }

    public void setFacing(int f) {
        this.facing = f;
        setChanged();
    }

    /** 灯箱是否横放（整根杆一起） */
    public boolean isHorizontal() {
        return horizontal;
    }

    public void setHorizontal(boolean b) {
        this.horizontal = b;
        setChanged();
    }

    /** 某个挂载位放的是什么（越界返回空） */
    public int getSlot(int i) {
        if (i < 0 || i >= slots.length) return SLOT_EMPTY;
        return slots[i];
    }

    public void setSlot(int i, int kind) {
        ensureSlots();
        if (i < 0 || i >= slots.length) return;
        slots[i] = kind;
        setChanged();
    }

    /** 一格里清空所有挂载 */
    public void clearSlots() {
        ensureSlots();
        java.util.Arrays.fill(slots, SLOT_EMPTY);
        java.util.Arrays.fill(slotRoundIcon, -1);
        setChanged();
    }

    /** 把 slots 数组长度对齐到当前横杆长度（多出来的截掉，缺的补空） */
    private void ensureSlots() {
        int n = getArmLength();
        if (slots.length == n && slotRoundIcon.length == n) return;
        int[] next = new int[n];
        System.arraycopy(slots, 0, next, 0, Math.min(slots.length, n));
        slots = next;
        int[] nextIcon = new int[n];
        java.util.Arrays.fill(nextIcon, -1);
        System.arraycopy(slotRoundIcon, 0, nextIcon, 0, Math.min(slotRoundIcon.length, n));
        slotRoundIcon = nextIcon;
    }

    public int getSlotRoundIcon(int i) {
        if (i < 0 || i >= slotRoundIcon.length) return -1;
        return slotRoundIcon[i];
    }

    public void setSlotRoundIcon(int i, int v) {
        ensureSlots();
        if (i < 0 || i >= slotRoundIcon.length) return;
        slotRoundIcon[i] = v;
        setChanged();
    }

    public void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    // 横杆世界几何（预览相机用）

    /**
      * 横杆在水平面上的方向单位向量（世界坐标）。
      * <p>
      * 和大牌模型同一套朝向：180° - facing*90° 绕 Y 转之后，模型本地 -X 轴的方向。
      * 0 北 → +X，1 东 → +Z，2 南 → -X，3 西 → -Z。
     */
    public static double[] armDir(int facing) {
        return switch (facing & 3) {
            case 1 -> new double[]{0.0, 1.0};
            case 2 -> new double[]{-1.0, 0.0};
            case 3 -> new double[]{0.0, -1.0};
            default -> new double[]{1.0, 0.0};
        };
    }

    /** 横杆起点（主杆转接头末端）的世界坐标 XZ */
    public double[] armStartXZ() {
        BlockPos p = getBlockPos();
        double[] d = armDir(getFacing());
        return new double[]{
                p.getX() + 0.5 + d[0] * -ARM_ROOT_X,
                p.getZ() + 0.5 + d[1] * -ARM_ROOT_X};
    }

    // 信号配时

    /** 配时周期（秒） */
    public static final int CYCLE_SECONDS = 72;
    /** 黄灯时长（秒）。国标与工程实践一般 3~5 秒，取 3 */
    public static final int YELLOW_SECONDS = 3;
    /** 直行相位绿灯（秒） */
    public static final int THROUGH_GREEN = 20;
    /** 左转保护相位绿灯（秒）。左转车流小，给得比直行短 */
    public static final int LEFT_GREEN = 10;

    /**
      * 这盏灯管的是南北向车流还是东西向车流。
      * <p>
      * 横杆沿 X 轴（facing 0/2）时灯面朝 ±Z，是从南/北驶来的车看到的灯 → 管南北；
      * 横杆沿 Z 轴（facing 1/3）时灯面朝 ±X → 管东西。
     */
    public boolean isNorthSouthGroup() {
        int f = getFacing() & 3;
        return f == 0 || f == 2;
    }

    private long phaseTick = Long.MIN_VALUE;
    private int phaseFacing, clientPhase;

    /**
      * 按灯的功能返回当前该亮的颜色："r" / "y" / "g"。
      * <p>
      * 采用四相位（带左转保护），时序：
      * <pre>
      * 0s        20s 23s      33s 36s      56s 59s      69s 72s
      * 南北直行: |-- 绿 --|黄|-- 红 -------|红 ---------|红 ---------|
      * 南北左转: |-- 红 -------|黄|-- 绿 --|黄|-- 红 -----|红 ---------|
      * 东西直行: |-- 红 --------------------|黄|-- 绿 --|黄|-- 红 -----|
      * 东西左转: |-- 红 ------------------------------|黄|-- 绿 --|黄|
      * </pre>
      * 左转灯（{@link #SLOT_LIGHT_LEFT}）只有在自己的左转相位才放行，
      * 直行相位期间它是红的 —— 这就是「左转独立时序」。
      * 直行灯（直行 / 右转 / 全灯）只在对应的直行相位放行。
      * <p>
      * 用世界时间直接算，同一路口的灯天然同步，不需要网络同步包。
     */
    public String activeColorFor(int kind) {
        net.minecraft.world.level.Level lv = getLevel();
        if (lv == null) return "r";
        long gameTime = lv.getGameTime();
        int facing = getFacing();
        boolean nsAxis = isNorthSouthGroup();
        int external;
        if (lv.isClientSide && phaseTick == gameTime && phaseFacing == facing) {
            external = clientPhase;
        } else {
            external = externalPhase(lv, gameTime, facing, nsAxis);
            if (lv.isClientSide) {
                phaseTick = gameTime;
                phaseFacing = facing;
                clientPhase = external;
            }
        }
        if (external >= 0) return external == 0 ? "g" : external == 1 ? "y" : "r";
        return cycleColor(gameTime, nsAxis, kind);
    }

    private int externalPhase(net.minecraft.world.level.Level lv, long gameTime, int facing, boolean nsAxis) {
        // 装了黑山车流时优先跟随它的放行相位 —— 否则「灯显示红、车却在走」。
        // 路口判定直接用大牌那套（SignContent.nearestJunction），保证路牌和灯认的是同一个路口；
        // 再拿那个路口坐标去查车流的相位桥，比"48 格内找最近"精确得多。
        // 它的红绿灯是两轴轮转（无左转保护），所以左转灯也只能跟直行同色。
        double[] jn = com.hzy.lupai.data.SignContent.nearestJunction(
                getBlockPos().getX() + 0.5, getBlockPos().getZ() + 0.5, facing,
                getBlockPos().getY());
        if (jn != null) {
            // ① 服务端：优先用客户端上报的车流相位（专用服上服务端自己拿不到车流数据）。
            // 没装车流 ⇒ 缓存永远是空的 ⇒ 这一步直接 -1，行为与以前完全一致。
            if (!lv.isClientSide) {
                int reported = com.hzy.lupai.data.TrafficPhaseCache.lookup(jn[0], jn[1], nsAxis, gameTime);
                if (reported >= 0) return reported;
            }
            // ② 同进程（单人 / 集成服务器）或客户端渲染：直接问车流的相位桥
            int tp = com.hzy.lupai.client.traffic.TrafficPulseSignals.resolve(
                    jn[0], jn[1], nsAxis, gameTime);
            return tp;
        }
        return -1;
    }

    public static String cycleColor(long gameTime, boolean nsAxis, int kind) {
        long sec = Math.floorMod(gameTime / 20L, (long) CYCLE_SECONDS);

        final long tg = THROUGH_GREEN;
        final long lg = LEFT_GREEN;
        final long y = YELLOW_SECONDS;

        // 相位窗口（NS 在前，EW 在后）
        final long nsThroughStart = 0, nsThroughEnd = nsThroughStart + tg;
        final long nsLeftStart = nsThroughEnd + y, nsLeftEnd = nsLeftStart + lg;
        final long ewThroughStart = nsLeftEnd + y, ewThroughEnd = ewThroughStart + tg;
        final long ewLeftStart = ewThroughEnd + y, ewLeftEnd = ewLeftStart + lg;

        boolean isLeft = (kind == SLOT_LIGHT_LEFT);
        boolean ns = nsAxis;

        long greenStart = ns ? (isLeft ? nsLeftStart : nsThroughStart)
                             : (isLeft ? ewLeftStart : ewThroughStart);
        long greenEnd = ns ? (isLeft ? nsLeftEnd : nsThroughEnd)
                           : (isLeft ? ewLeftEnd : ewThroughEnd);

        if (sec >= greenStart && sec < greenEnd) return "g";
        if (sec >= greenEnd && sec < greenEnd + y) return "y";
        return "r";
    }

    /** 兼容旧调用：默认按「直行灯」算 */
    public String activeColor() {
        return activeColorFor(SLOT_LIGHT_FULL);
    }

    /** 横杆末端的世界坐标 XZ */
    public double[] armEndXZ() {
        BlockPos p = getBlockPos();
        double[] d = armDir(getFacing());
        double len = getArmLength() + 1.0;
        return new double[]{
                p.getX() + 0.5 + d[0] * len,
                p.getZ() + 0.5 + d[1] * len};
    }

    /** 横杆轴心的世界 Y */
    public double armY() {
        return getBlockPos().getY() + ARM_Y;
    }

    /** 第 i 格的中心点（世界坐标 XZ） */
    public double[] slotCenterXZ(int i) {
        BlockPos p = getBlockPos();
        double[] d = armDir(getFacing());
        double t = SLOT_X_BASE + i;
        return new double[]{
                p.getX() + 0.5 + d[0] * t,
                p.getZ() + 0.5 + d[1] * t};
    }

    // NBT

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("ArmLength", getArmLength());
        tag.putString("RoadCn", getRoadCn());
        tag.putString("RoadEn", getRoadEn());
        tag.putBoolean("RoadManual", roadManual);
        tag.putString("DirImage", getDirImage());
        tag.putInt("Facing", facing);
        tag.putBoolean("CamSaved", camSaved);
        if (camSaved) {
            tag.putFloat("CamX", camX);
            tag.putFloat("CamY", camY);
            tag.putFloat("CamZ", camZ);
            tag.putFloat("CamYaw", camYaw);
            tag.putFloat("CamPitch", camPitch);
        }
        ListTag list = new ListTag();
        // 这里绝对不能调 ensureSlots()：它会就地改写 slots 字段。
        // 而 saveAdditional 会被 getUpdateTag() 调用（每次 sync 广播都走一遍），
        // 一旦 armLength 和 slots.length 不同步，就会把槽位截断或补 0，
        // 然后这个被改坏的值既广播给客户端、又存进磁盘 —— 数据永久丢失。
        // 序列化必须是只读的：按 armLength 读，缺的位置补“空”就行。
        int n = getArmLength();
        for (int i = 0; i < n; i++) {
            list.add(IntTag.valueOf(i < slots.length ? slots[i] : SLOT_EMPTY));
        }
        tag.put("Slots", list);
        int[] ri = new int[n];
        for (int i = 0; i < n; i++) ri[i] = i < slotRoundIcon.length ? slotRoundIcon[i] : -1;
        tag.putIntArray("SlotRoundIcons", ri);
        tag.putBoolean("Horizontal", horizontal);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        // 服务端也要有一份灯表：MTR 的列车逻辑跑在服务端线程，客户端那份索引它看不到
        com.hzy.lupai.mtr.MtrSignalRegistry.register(this);
    }

    @Override
    public void setRemoved() {
        com.hzy.lupai.mtr.MtrSignalRegistry.unregister(this);
        super.setRemoved();
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        armLength = tag.contains("ArmLength") ? tag.getInt("ArmLength") : DEFAULT_ARM;
        roadCn = tag.contains("RoadCn") ? tag.getString("RoadCn") : "";
        roadEn = tag.contains("RoadEn") ? tag.getString("RoadEn") : "";
        roadManual = tag.contains("RoadManual") && tag.getBoolean("RoadManual");
        dirImage = tag.contains("DirImage") ? tag.getString("DirImage") : "";
        facing = tag.getInt("Facing");
        horizontal = tag.contains("Horizontal") && tag.getBoolean("Horizontal");
        camSaved = tag.contains("CamSaved") && tag.getBoolean("CamSaved");
        if (camSaved) {
            camX = tag.getFloat("CamX");
            camY = tag.getFloat("CamY");
            camZ = tag.getFloat("CamZ");
            camYaw = tag.getFloat("CamYaw");
            camPitch = tag.getFloat("CamPitch");
        }
        slots = new int[getArmLength()];
        if (tag.contains("Slots")) {
            ListTag list = tag.getList("Slots", 3);   // 3 = INT
            for (int i = 0; i < Math.min(list.size(), slots.length); i++) {
                slots[i] = list.getInt(i);
            }
        }
        slotRoundIcon = new int[getArmLength()];
        java.util.Arrays.fill(slotRoundIcon, -1);
        int[] ri = tag.getIntArray("SlotRoundIcons");
        for (int i = 0; i < Math.min(ri.length, slotRoundIcon.length); i++) slotRoundIcon[i] = ri[i];
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
