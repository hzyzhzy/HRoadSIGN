param(
    [string]$Jdk = 'C:\Program Files\Java\jdk-21'
)

# 独立离线数值回归：只编译 RoadCurve 与本测试，不运行 Gradle、不启动游戏、不改存档。
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$out = Join-Path $root 'build\road-curve\classes'
New-Item -ItemType Directory -Force -Path $out | Out-Null

$cpFile = Join-Path $root 'build\classpath\runClient_minecraftClasspath.txt'
if (-not (Test-Path -LiteralPath $cpFile)) {
    throw "缺少现有开发类路径文件：$cpFile"
}
$cpLines = [IO.File]::ReadAllLines($cpFile, [Text.Encoding]::UTF8) |
    ForEach-Object { $_.Trim().TrimStart([char]0xFEFF) } |
    Where-Object { $_ -ne '' }
$classPath = (@($out) + $cpLines) -join [IO.Path]::PathSeparator
$oldClassPath = $env:CLASSPATH
$oldOutputEncoding = [Console]::OutputEncoding
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
$env:CLASSPATH = $classPath
try {
    $javac = Join-Path $Jdk 'bin\javac.exe'
    $java = Join-Path $Jdk 'bin\java.exe'
    & $javac -proc:none --release 17 -encoding UTF-8 -Xlint:all -d $out `
        (Join-Path $root 'src\main\java\com\hzy\lupai\road\RoadCurve.java') `
        (Join-Path $PSScriptRoot 'RoadCurveTest.java')
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & $java '-Dfile.encoding=UTF-8' '-Djava.awt.headless=true' -Xmx512m -ea `
        com.hzy.lupai.road.RoadCurveTest
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
finally {
    $env:CLASSPATH = $oldClassPath
    [Console]::OutputEncoding = $oldOutputEncoding
}
