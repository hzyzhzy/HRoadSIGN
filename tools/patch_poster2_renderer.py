# -*- coding: utf-8 -*-
"""把「双面模型」接到 POSTER2 上；POSTER 恢复用 big.obj。"""
import io, sys

# ---------- SignRenderer ----------
P = r'src\main\java\com\hzy\lupai\client\SignRenderer.java'
s = io.open(P, encoding='utf-8').read()

s = s.replace('posterModel = loadObj("/assets/lupai/models/sign/poster.obj");',
              'poster2Model = loadObj("/assets/lupai/models/sign/poster2.obj");')
s = s.replace('    /** 海报牌专用模型：整块牌外移 + 另一侧镜像一份（tools/gen_poster_obj.py 生成） */\n    private static ObjModel posterModel;',
              '    /** 双面海报牌专用模型：整块牌外移 + 另一侧镜像一份（tools/gen_poster2_obj.py 生成） */\n    private static ObjModel poster2Model;')
s = s.replace('''        boolean posterKind = state.getBlock() instanceof SignBlock sbp
                && sbp.kind() == SignBlock.Kind.POSTER;
        boolean big = state.getBlock() instanceof SignBlock sb
                && (sb.kind() == SignBlock.Kind.BIG || sb.kind() == SignBlock.Kind.POSTER);
        // 海报牌用 poster.obj（双面：左右各一块牌），普通大牌仍用 big.obj
        ObjModel model = posterKind ? (posterModel != null ? posterModel : bigModel)
                : (big ? bigModel : smallModel);''',
'''        // 双面海报牌（POSTER2）用 poster2.obj（左右各一块牌）；普通海报牌/大牌仍用 big.obj
        boolean poster2Kind = state.getBlock() instanceof SignBlock sbp
                && sbp.kind() == SignBlock.Kind.POSTER2;
        boolean big = state.getBlock() instanceof SignBlock sb
                && (sb.kind() == SignBlock.Kind.BIG || sb.kind() == SignBlock.Kind.POSTER
                    || sb.kind() == SignBlock.Kind.POSTER2);
        ObjModel model = poster2Kind ? (poster2Model != null ? poster2Model : bigModel)
                : (big ? bigModel : smallModel);''')
# 右侧贴图只在双面牌上算
s = s.replace('        if (posterKind) {\n            try {\n                BufferedImage texR',
              '        if (poster2Kind) {\n            try {\n                BufferedImage texR')
io.open(P, 'w', encoding='utf-8').write(s)
print('SignRenderer: POSTER2 -> poster2.obj')

# ---------- SignDataProvider ----------
P2 = r'src\main\java\com\hzy\lupai\client\SignDataProvider.java'
s2 = io.open(P2, encoding='utf-8').read()
s2 = s2.replace('''        boolean isPoster = be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock sb
                && sb.kind() == com.hzy.lupai.block.SignBlock.Kind.POSTER;''',
'''        boolean isPoster = be.getBlockState().getBlock() instanceof com.hzy.lupai.block.SignBlock sb
                && (sb.kind() == com.hzy.lupai.block.SignBlock.Kind.POSTER
                    || sb.kind() == com.hzy.lupai.block.SignBlock.Kind.POSTER2);''')
io.open(P2, 'w', encoding='utf-8').write(s2)
print('SignDataProvider: isPoster 含 POSTER2')

# ---------- PosterCommand ----------
P3 = r'src\main\java\com\hzy\lupai\command\PosterCommand.java'
if not __import__('os').path.isfile(P3):
    import glob
    cands = glob.glob(r'src\main\java\com\hzy\lupai\**\PosterCommand.java', recursive=True)
    P3 = cands[0] if cands else None
if P3:
    s3 = io.open(P3, encoding='utf-8').read()
    s3 = s3.replace('|| sb.kind() != SignBlock.Kind.POSTER) continue;',
                    '|| (sb.kind() != SignBlock.Kind.POSTER && sb.kind() != SignBlock.Kind.POSTER2)) continue;')
    io.open(P3, 'w', encoding='utf-8').write(s3)
    print('PosterCommand 已补 POSTER2')
