# -*- coding: utf-8 -*-
"""接入「牌面比例」：SignRenderer 按比例选模型；SignDataProvider 贴图画布按比例（高度不变）。"""
import io, sys

# ---------------- SignRenderer ----------------
P = r'src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(P, encoding='utf-8').read()
if 'ratioTag' in s:
    print('SignRenderer 已改过'); sys.exit(0)

# 1) 比例模型缓存 + 辅助方法（加在 loadObj 前面）
anchor = '''    private static ObjModel loadObj(String path) {'''
add = '''    /** 比例编码 → 文件名后缀：0=64（6:4）1=54（5:4）2=43（4:3） */
    private static String ratioTag(int r) {
        return r == 1 ? "54" : (r == 2 ? "43" : "64");
    }

    /** 按比例生成的模型缓存（big_54/big_43/poster2_<L>_<R>.obj） */
    private static final Map<String, ObjModel> RATIO_MODELS = new HashMap<>();

    private static ObjModel ratioModel(String name) {
        if (RATIO_MODELS.containsKey(name)) return RATIO_MODELS.get(name);
        ObjModel m = loadObj("/assets/lupai/models/sign/" + name);
        RATIO_MODELS.put(name, m);
        return m;
    }

''' + anchor
assert anchor in s, 'loadObj 锚点未匹配'
s = s.replace(anchor, add, 1)

# 2) 模型选择：按 BE 的比例字段选对应模型
old = '''        ObjModel model = poster2Kind ? (poster2Model != null ? poster2Model : bigModel)
                : (big ? bigModel : smallModel);
        if (model == null) return;'''
new = '''        // 牌面比例（每块牌各自，双面牌左右可以不同）：按比例选模型
        int ratioL = be.getPosterRatio();
        int ratioR = poster2Kind ? be.getPosterRatio2() : 0;
        boolean posterKind = state.getBlock() instanceof SignBlock sbk
                && sbk.kind() == SignBlock.Kind.POSTER;
        ObjModel model;
        if (poster2Kind) {
            // poster2_<左>_<右>.obj（9 种组合）；加载失败退回 6:4 的旧模型
            model = ratioModel("poster2_" + ratioTag(ratioL) + "_" + ratioTag(ratioR) + ".obj");
            if (model == null) model = poster2Model != null ? poster2Model : bigModel;
        } else if (posterKind) {
            // 单面海报牌：6:4 = big.obj（原样），5:4/4:3 = big_54/big_43.obj
            model = ratioL == 0 ? bigModel
                    : ratioModel("big_" + ratioTag(ratioL) + ".obj");
            if (model == null) model = bigModel;
        } else {
            model = big ? bigModel : smallModel;
        }
        if (model == null) return;'''
assert old in s, '模型选择锚点未匹配'
s = s.replace(old, new, 1)

# 3) sig 加比例（模型/贴图尺寸变了必须重画）
old = '''                + "|p2" + be.getPosterIndex2() + "|" + be.getPosterName2()'''
new = '''                + "|p2" + be.getPosterIndex2() + "|" + be.getPosterName2()
                // 牌面比例也进签名：改了比例 → 模型和贴图尺寸都变，必须重画
                + "|r" + be.getPosterRatio() + "|r2" + be.getPosterRatio2()'''
assert old in s, 'sig 锚点未匹配'
s = s.replace(old, new, 1)

io.open(P, 'w', encoding='utf-8').write(s)
print('SignRenderer 已改：按比例选模型 + sig 加比例')

# ---------------- SignDataProvider ----------------
P2 = r'src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s2 = io.open(P2, encoding='utf-8').read()
old = '''        ensureAssets();
        int cw = (bigBase != null) ? bigBase.getWidth() : 2268;
        int ch = (bigBase != null) ? bigBase.getHeight() : 1513;

        String name = side == 1 ? be.getPosterName2() : be.getPosterName();'''
new = '''        ensureAssets();
        // 牌面高度像素不变，宽度按该侧的比例算（6:4=1.5 用原来的 2268，5:4/4:3 按 ch 推）
        int ch = (bigBase != null) ? bigBase.getHeight() : 1513;
        int ratioCode = be.getPosterRatio(side);
        int cw = ratioCode == 0 ? ((bigBase != null) ? bigBase.getWidth() : 2268)
                : Math.max(1, (int) Math.round(ch * com.hzy.lupai.block.SignBlockEntity.ratioWH(ratioCode)));

        String name = side == 1 ? be.getPosterName2() : be.getPosterName();'''
assert old in s2, 'posterTexture 锚点未匹配'
s2 = s2.replace(old, new, 1)
io.open(P2, 'w', encoding='utf-8').write(s2)
print('SignDataProvider 已改：贴图画布宽度按比例')
