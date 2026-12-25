"""只在 build/road-game 内启动 Forge 测试世界。"""
import gzip, struct, subprocess
from pathlib import Path

root = Path(__file__).resolve().parents[2]
path = root / 'build/road-game/resources/data/lupai/structures/road_empty.nbt'
path.parent.mkdir(exist_ok=True, parents=True)

def key(name):
    return struct.pack('>H', len(name)) + name.encode()

nbt = (b'\x0a\0\0\x03' + key('DataVersion') + struct.pack('>i', 3465)
       + b'\x09' + key('size') + struct.pack('>Biiii', 3, 3, 12, 8, 12)
       + b'\x09' + key('palette') + struct.pack('>Bi', 10, 1) + b'\x08' + key('Name') + key('minecraft:air') + b'\0'
       + b'\x09' + key('blocks') + struct.pack('>Bi', 10, 0)
       + b'\x09' + key('entities') + struct.pack('>Bi', 10, 0) + b'\0')
path.write_bytes(gzip.compress(nbt))
log = root/'build/road-game/gradle.log'
with log.open('wb') as out:
    result = subprocess.run([str(root/'gradlew.bat'), '-I', 'tools/road-authoring/gametest.gradle',
                'runGameTestServer', '--offline', '--console=plain'], cwd=root, stdout=out, stderr=subprocess.STDOUT)
text = log.read_bytes()
if result.returncode or b'ROAD_TRANSACTION_PASS' not in text or b'ROAD_PRESERVE_PASS' not in text:
    raise SystemExit(f'GameTest failed: {log}')
print('PASS Forge road transaction')
