"""使用现有开发类路径验证正式道路源码的纯逻辑，不启游戏。"""
import os
from pathlib import Path
import subprocess
import sys

here = Path(__file__).resolve().parent
root = here.parents[1]
out = root / 'build/road-authoring-pure'
out.mkdir(parents=True, exist_ok=True)
classes = root / 'build/classes/java/main'
src = root / 'src/main/java/com/hzy/lupai'
cp = (root / 'build/classpath/runClient_minecraftClasspath.txt').read_text(encoding='utf-8-sig').splitlines()
env = dict(os.environ, CLASSPATH=os.pathsep.join([str(classes), '.', str(root/'src/main/resources'), *[p for p in cp if p.strip()]]))
jdk = Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Java/jdk-21'))

def run(tool, *params):
    subprocess.run([str(jdk / 'bin' / tool), *params], cwd=out, env=env, check=True)

draft_test = here.parent / 'road-draft' / 'RoadDraftHitTest.java'
sources = [str(here/'RoadAuthoringTest.java'), str(here/'PlacementDryRun.java'), str(here/'RoadMeshTest.java')]
if draft_test.is_file():
    sources.append(str(draft_test))
run('javac', '-proc:none', '--release', '17', '-encoding', 'UTF-8', '-d', str(out), *sources)
run('java', '-Djava.awt.headless=true', '-Xmx512m', '-ea', 'com.hzy.lupai.client.road.RoadAuthoringTest')
run('java', '-Djava.awt.headless=true', '-Xmx512m', '-ea', 'com.hzy.lupai.road.PlacementDryRun')
run('java', '-Djava.awt.headless=true', '-Xmx512m', '-ea', 'com.hzy.lupai.client.road.RoadMeshTest')
if draft_test.is_file():
    run('java', '-Djava.awt.headless=true', '-Xmx512m', '-ea', 'com.hzy.lupai.client.road.RoadDraftHitTest')
if len(sys.argv) == 2:
    env['CLASSPATH'] += os.pathsep + str(Path(sys.argv[1]).resolve(strict=True))
    run('javac', '-proc:none', '--release', '17', '-encoding', 'UTF-8', '-d', str(out), str(here/'HowToGoTest.java'))
    run('java', '-Djava.awt.headless=true', '-Xmx512m', '-ea', 'com.hzy.lupai.client.road.HowToGoTest')
