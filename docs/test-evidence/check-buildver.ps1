# 发布前硬门：六格 jar 的「源码新鲜度 + BUILD_VER 一致性」一次查完
#
# 两条判据（任一不过就重编那一格）：
#   ① 新鲜度：jar 的 mtime 必须 ≥ SignContent.java 的 mtime
#      —— BUILD_VER 是编译期常量，SignContent 一改（哪怕只改 BUILD_VER 一行），
#         所有格的 jar 就一起过期；用户装上新版看到的还是旧牌面，D3 的缓存失效修复等于白做。
#      （这条判据由 fabric-1201 提出，比「看整棵源码最新 mtime」更精准：直接盯住那个常量所在文件）
#   ② 一致性：jar 里折进去的 `|v<N>` 必须严格等于源码当前 `BUILD_VER`
#      —— 防「编了但编的是旧值」（例如从别的分支拷了 jar，或构建缓存异常）
#
# 用法：
#   # 六格一次全查（默认路径，缺的格子标 SKIP 不报错）
#   powershell -File check-buildver.ps1 -All
#   # 单格
#   powershell -File check-buildver.ps1 -Jar <jar路径> [-Expected <数字>]
#
# 退出码：0 = 全部 PASS（或无可查格子）/ 2 = 有 FAIL / 3 = 环境问题（读不到源码等）
param(
    [string]$Jar = '',
    [int]$Expected = -1,
    [switch]$All,
    [string]$SignContent = 'C:\Users\hzy\mcstudio\HZY Road Signs\src\main\java\com\hzy\lupai\data\SignContent.java'
)

Add-Type -AssemblyName System.IO.Compression.FileSystem

if (-not (Test-Path $SignContent)) { Write-Output "SOURCE_NOT_FOUND: $SignContent"; exit 3 }

# ---- 源码侧：BUILD_VER 的值与 mtime ----
$srcMtime = (Get-Item $SignContent).LastWriteTime
if ($Expected -lt 0) {
    $m = Select-String -Path $SignContent -Pattern 'BUILD_VER\s*=\s*(\d+)' | Select-Object -First 1
    if (-not $m) { Write-Output "BUILD_VER_NOT_PARSED"; exit 3 }
    $Expected = [int]$m.Matches[0].Groups[1].Value
}

function Check-One([string]$path) {
    $r = [ordered]@{ ok = $false; ver = ''; note = '' }
    if (-not (Test-Path $path)) { $r.note = 'JAR_NOT_FOUND'; return $r }
    $jarMtime = (Get-Item $path).LastWriteTime

    # 读常量池里的 |v<N>
    $z = [IO.Compression.ZipFile]::OpenRead($path)
    try {
        $e = $z.Entries | Where-Object { $_.FullName -eq 'com/hzy/lupai/client/SignRenderer.class' }
        if (-not $e) { $r.note = 'CLASS_NOT_FOUND'; return $r }
        $ms = New-Object IO.MemoryStream
        $st = $e.Open(); $st.CopyTo($ms); $st.Dispose()
        $txt = [Text.Encoding]::UTF8.GetString($ms.ToArray())
    } finally { $z.Dispose() }

    $found = @([regex]::Matches($txt, '\|v(\d+)') | ForEach-Object { [int]$_.Groups[1].Value } | Sort-Object -Unique)
    if ($found.Count -eq 0) { $r.note = 'NO_MARKER（D3 的 BUILD_VER 没进签名？）'; return $r }
    $r.ver = '|v' + ($found -join ',')

    # ① 新鲜度
    if ($jarMtime -lt $srcMtime) {
        $r.note = ("STALE：jar {0} < SignContent {1}" -f $jarMtime.ToString('HH:mm:ss'), $srcMtime.ToString('HH:mm:ss'))
        return $r
    }
    # ② 值一致
    if (-not ($found -contains $Expected)) {
        $r.note = ("VER_MISMATCH：jar={0} 源码={1}" -f $r.ver, $Expected)
        return $r
    }
    $r.ok = $true
    $r.note = ("OK（{0}，jar {1} ≥ 源码 {2}）" -f $r.ver, $jarMtime.ToString('HH:mm:ss'), $srcMtime.ToString('HH:mm:ss'))
    return $r
}

$targets = if ($All.IsPresent) {
    [ordered]@{
        '1.21.1 Forge'  = 'C:\Users\hzy\mcstudio\hrsign-1211-forge\build\libs\HRoadSIGN-0.1.0+mc1.21.1-forge.jar'
        '1.21.1 Fabric' = 'C:\Users\hzy\mcstudio\hrsign-1211-fabric\build\libs\HRoadSIGN-0.1.0+mc1.21.1-fabric.jar'
        '1.20.1 Fabric' = 'C:\Users\hzy\mcstudio\hrsign-1201-fabric\build\libs\HRoadSIGN-0.1.0+mc1.20.1-fabric.jar'
        '1.20.1 Forge'  = 'C:\Users\hzy\mcstudio\HZY Road Signs\build\libs\HRoadSIGN-0.1.0.jar'
        '1.19.2 Forge'  = 'C:\Users\hzy\mcstudio\hrsign-1192-forge\build\libs\HRoadSIGN-0.1.0+mc1.19.2-forge.jar'
        '1.19.2 Fabric' = 'C:\Users\hzy\mcstudio\hrsign-1192-fabric\build\libs\HRoadSIGN-0.1.0+mc1.19.2-fabric.jar'
    }
} else {
    if (-not $Jar) { Write-Output 'USAGE: -Jar <path> | -All'; exit 3 }
    [ordered]@{ (Split-Path $Jar -Leaf) = $Jar }
}

Write-Output ("源码 BUILD_VER = {0}   SignContent mtime = {1}" -f $Expected, $srcMtime.ToString('yyyy-MM-dd HH:mm:ss'))
$fail = 0; $skip = 0; $pass = 0
foreach ($k in $targets.Keys) {
    $r = Check-One $targets[$k]
    if ($r.note -eq 'JAR_NOT_FOUND') { $skip++; Write-Output ("  SKIP  {0,-14} jar 不存在" -f $k); continue }
    if ($r.ok) { $pass++; Write-Output ("  PASS  {0,-14} {1}" -f $k, $r.note) }
    else { $fail++; Write-Output ("  FAIL  {0,-14} {1}" -f $k, $r.note) }
}
Write-Output ("---- 结论：PASS {0} / FAIL {1} / SKIP {2}" -f $pass, $fail, $skip)
if ($fail -gt 0) { exit 2 } else { exit 0 }
