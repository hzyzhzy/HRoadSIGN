"""只跑独立的道路实验，不启动游戏、不改游戏目录。依赖本工程已有的 ForgeGradle 开发类路径。"""
from pathlib import Path
import argparse
import hashlib
import os
import subprocess

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
BUILD = ROOT / 'build'
OUT = BUILD / 'road-probe'
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('yuushya', type=Path, help='本机悠夏 2.2.3 的 jar 路径')
parser.add_argument('--jdk', type=Path, default=os.environ.get('JAVA_HOME'), help='JDK 17 或 21')
parser.add_argument('--iv', type=Path, help='额外回放本机 IV 1.20.1-24.0.0 的两条碰撞路径')
args = parser.parse_args()
jar = args.yuushya.resolve(strict=True)
cp = (BUILD / 'classpath/runClient_minecraftClasspath.txt').read_text(encoding='utf-8-sig').splitlines()
extras = []
if args.iv:
    iv = args.iv.resolve(strict=True)
    if hashlib.sha256(iv.read_bytes()).hexdigest() != '274c68a6b6cf9bd5fd97af8358ce2d58fed2a49685f20079d744e8b74800277b':
        parser.error('当前回放只核对过 IV 1.20.1-24.0.0 指定构建，拒绝对未知版本套用映射。')
    extras = sorted((HERE / 'iv').glob('*.java'))
    OUT = OUT / 'iv'
OUT.mkdir(parents=True, exist_ok=True)
# ObjModel 只用到了主类的日志。隔离这个入口，避免并行编译或初始化正式模组。
logger = OUT / 'Lupai.java'
logger.write_text('package com.hzy.lupai; public final class Lupai { '
                  'public static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("road-probe"); }\n',
                  encoding='utf-8')
# 通过子进程环境传类路径，避免命令行长度限制和参数文件中文路径编码差异。
paths = ['.', *[Path(p).as_posix() for p in cp if p.strip()]]
if args.iv:
    paths.append(str(iv))
env = dict(os.environ, CLASSPATH=os.pathsep.join(paths))

def execute(tool, *params):
    exe = args.jdk / 'bin' / tool if args.jdk else tool
    subprocess.run([str(exe), *params], cwd=OUT, env=env, check=True)

execute('javac', '-proc:none', '--release', '17', '-encoding', 'UTF-8', '-d', '.', logger,
        ROOT / 'src/main/java/com/hzy/lupai/render/ObjModel.java', *sorted(HERE.glob('*.java')), *extras)
execute('java', '-Djava.awt.headless=true', '-Xmx768m', '-ea', 'IvProbe' if args.iv else 'RoadProbe',
        jar, ROOT / 'src/main/resources/assets/lupai/models/decor')
