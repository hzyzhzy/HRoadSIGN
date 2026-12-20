"""只跑独立的道路实验，不启动游戏、不改游戏目录。依赖本工程已有的 ForgeGradle 开发类路径。"""
from pathlib import Path
import argparse
import os
import subprocess

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
BUILD = ROOT / 'build'
OUT = BUILD / 'road-probe'
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('yuushya', type=Path, help='本机悠夏 2.2.3 的 jar 路径')
parser.add_argument('--jdk', type=Path, default=os.environ.get('JAVA_HOME'), help='JDK 17 或 21')
args = parser.parse_args()
jar = args.yuushya.resolve(strict=True)
cp = (BUILD / 'classpath/runClient_minecraftClasspath.txt').read_text(encoding='utf-8-sig').splitlines()
OUT.mkdir(parents=True, exist_ok=True)
# ObjModel 只用到了主类的日志。隔离这个入口，避免并行编译或初始化正式模组。
logger = OUT / 'Lupai.java'
logger.write_text('package com.hzy.lupai; public final class Lupai { '
                  'public static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("road-probe"); }\n',
                  encoding='utf-8')
# Windows 的命令行长度有限，开发依赖走参数文件。
classpath = os.pathsep.join(['.', *[Path(p).as_posix() for p in cp if p.strip()]])
(OUT / 'classpath.args').write_text(f'-classpath "{classpath}"\n', encoding='utf-8')

def execute(tool, *params):
    exe = args.jdk / 'bin' / tool if args.jdk else tool
    subprocess.run([str(exe), *params], cwd=OUT, check=True)

execute('javac', '-proc:none', '--release', '17', '-encoding', 'UTF-8', '@classpath.args', '-d', '.', logger,
        ROOT / 'src/main/java/com/hzy/lupai/render/ObjModel.java', *sorted(HERE.glob('*.java')))
execute('java', '-Djava.awt.headless=true', '-Xmx768m', '-ea', '@classpath.args', 'RoadProbe',
        jar, ROOT / 'src/main/resources/assets/lupai/models/decor')
