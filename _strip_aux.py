# -*- coding: utf-8 -*-
"""规则：小牌一律不显示「辅道 / 辅路」，英文也不显示 Aux.（大牌不受影响）。"""
import io

p = r'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s = io.open(p, encoding='utf-8').read()

# 1) 工具方法
anchor = '''    /** 把「中文|English」拆成 {中文, 英文}；没有竖线就只换中文，英文沿用 fallback */'''
helper = '''    /**
     * 小牌的显示规则：不写「辅道 / 辅路」这种附属道路后缀，英文对应去掉 Aux. / Auxiliary。
     * 大牌不套这条规则（大牌版面本来就区分主路和辅路）。
     */
    private static String stripAux(String s) {
        if (s == null) return "";
        return s.replace("辅道", "").replace("辅路", "").trim();
    }

    private static String stripAuxEn(String s) {
        if (s == null) return "";
        String out = s.replaceAll("(?i)\\\\s*\\\\bAuxiliary\\\\b\\\\.?", " ")
                .replaceAll("(?i)\\\\s*\\\\bAux\\\\b\\\\.?", " ")
                .replaceAll("\\\\s{2,}", " ")
                .trim();
        return out.isEmpty() ? s : out;
    }

''' + anchor
assert anchor in s
s = s.replace(anchor, helper, 1)

# 2) 在生成小牌前统一套用（含背面）
old = '''        final String fCn = cn;
        final String fEn = en;
        final String bCn = backCn;
        final String bEn = backEn;'''
new = '''        // 小牌规则：一律不写「辅道 / 辅路」，英文也不写 Aux.
        cn = stripAux(cn);
        en = stripAuxEn(en);
        backCn = stripAux(backCn);
        backEn = stripAuxEn(backEn);

        final String fCn = cn;
        final String fEn = en;
        final String bCn = backCn;
        final String bEn = backEn;'''
assert old in s, 'small final'
s = s.replace(old, new, 1)

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('小牌去辅道 ok:', 'stripAux' in s)
