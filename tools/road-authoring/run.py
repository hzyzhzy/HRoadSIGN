"""使用现有开发类路径验证正式道路源码的纯逻辑，不启游戏。"""
import os
from pathlib import Path
import subprocess

here = Path(__file__).resolve().parent
root = here.parents[1]
out = root / 'build/road-authoring-pure'
out.mkdir(parents=True, exist_ok=True)
classes = root / 'build/road-compile-private'
src = root / 'src/main/java/com/hzy/lupai'
cp = (root / 'build/classpath/runClient_minecraftClasspath.txt').read_text(encoding='utf-8-sig').splitlines()
env = dict(os.environ, CLASSPATH=os.pathsep.join(['.', str(classes), *[p for p in cp if p.strip()]]))
jdk = Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Java/jdk-21'))

def run(tool, *params):
    subprocess.run([str(jdk / 'bin' / tool), *params], cwd=out, env=env, check=True)

run('javac', '-proc:none', '--release', '17', '-encoding', 'UTF-8', '-d', str(out),
    str(src/'client/road/RoadDraft.java'), str(here/'RoadAuthoringTest.java'))
run('java', '-Djava.awt.headless=true', '-Xmx512m', '-ea', 'com.hzy.lupai.client.road.RoadAuthoringTest')
