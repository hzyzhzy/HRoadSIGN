"""在独立测试世界副本里绘制道路并截图，不打开开发存档。"""
from pathlib import Path
import shutil, subprocess, tempfile, sys

root = Path(__file__).resolve().parents[2]
base = root/'build/road-game'
(base/'input').mkdir(exist_ok=True)
shutil.copyfile(next((root/'run/mods/_disabled').glob('*yuushya-1.20.1-forge-2.2.3.jar')), base/'input/yuushya-forge-2.2.3.jar')
world = max(base.glob('world-*/world/level.dat'), key=lambda path: path.stat().st_mtime).parent
target = Path(tempfile.mkdtemp(prefix='visual-', dir=base))
shutil.copytree(world, target/'saves/新的世界', ignore=shutil.ignore_patterns('session.lock'))
for name in ('lupai_road_data.dat', 'lupai_preserve.dat'):
    (target/'saves/新的世界/data'/name).unlink(missing_ok=True)
print(target, flush=True)
if len(sys.argv) == 2:
    (target/'mods').mkdir()
    shutil.copy2(Path(sys.argv[1]).resolve(strict=True), target/'mods')
with (target/'gradle.log').open('wb') as out:
    subprocess.run([str(root/'gradlew.bat'), '-I', 'tools/road-authoring/visual.gradle',
        '-ProadSandbox=' + str(target.relative_to(root)), 'runClient', '--offline', '--console=plain'],
        cwd=root, stdout=out, stderr=subprocess.STDOUT, check=True)
log = (target/'gradle.log').read_bytes()
assert b'ROAD_VISUAL_READY' in log and b'failures=0 ' in log and b'blocked=0 ' in log, '场景、接触或通行检测失败'
assert b'serverLoaded=false' in log, '服务端旧区块仍加载，不能算远景卸载验收'
assert all((target/'screenshots'/name).is_file() for name in ('road.png','near.png','bridge.png','far.png','return.png')), '未生成全部道路截图'
