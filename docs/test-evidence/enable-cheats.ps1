# 把存档 level.dat 里的 allowCommands 打开（= 世界允许作弊）
#
# 为什么需要它：t6 第一轮测 1.21.1 Forge 时，工坊探针把 `gamemode creative` / `fill` / `tp`
# 注入进去全变成「Unknown or incomplete command」+ `[CHAT] ...<--[HERE]`，
# 被记成「探针命令通道失效（F1）」。实测真因是**世界没开作弊**：
#   · 客户端没有命令树 ⇒ 任何命令都会被当成未知命令；
#   · 界面上就是「命令被当聊天发出去」的样子，很容易误判成探针 bug。
# level.dat 里 allowCommands 是一个 TAG_Byte（0/1），原地改这一字节即可，
# 不触碰 NBT 结构，也不需要进游戏点「Open to LAN」再退出（那样并不会持久化）。
#
# 用法：powershell -File enable-cheats.ps1 -LevelDat "C:\...\run\saves\FlatTest\level.dat"
param(
    [Parameter(Mandatory = $true)][string]$LevelDat
)

if (-not (Test-Path $LevelDat)) { Write-Output "NOT_FOUND: $LevelDat"; exit 2 }

# 解压 → 改字节 → 重新压缩（gzip）
$in = [IO.File]::OpenRead($LevelDat)
$gz = New-Object IO.Compression.GzipStream($in, [IO.Compression.CompressionMode]::Decompress)
$ms = New-Object IO.MemoryStream
$gz.CopyTo($ms)
$gz.Dispose(); $in.Dispose()
$b = $ms.ToArray(); $ms.Dispose()

$pat = [byte[]](0x01, 0x00, 0x0D) + [Text.Encoding]::ASCII.GetBytes('allowCommands')
$idx = -1
for ($i = 0; $i -le $b.Length - $pat.Length; $i++) {
    $ok = $true
    for ($k = 0; $k -lt $pat.Length; $k++) { if ($b[$i + $k] -ne $pat[$k]) { $ok = $false; break } }
    if ($ok) { $idx = $i; break }
}
if ($idx -lt 0) { Write-Output 'KEY_NOT_FOUND: allowCommands'; exit 3 }

$valPos = $idx + $pat.Length
$old = $b[$valPos]
Write-Output ("before: allowCommands=$old")

if ($old -ne 1) {
    $b[$valPos] = 1
    # 覆盖前留一份 .bak（只在第一次生成）
    $bak = "$LevelDat.bak-before-cheats"
    if (-not (Test-Path $bak)) { Copy-Item $LevelDat $bak }
    $out = [IO.File]::Create($LevelDat)
    $gzOut = New-Object IO.Compression.GzipStream($out, [IO.Compression.CompressionMode]::Compress)
    $gzOut.Write($b, 0, $b.Length)
    $gzOut.Dispose(); $out.Dispose()
    Write-Output "after : allowCommands=1 (已写回，备份 $bak)"
} else {
    Write-Output 'after : allowCommands=1（本来就是开的，未改动）'
}
