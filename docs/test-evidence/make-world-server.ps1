# 起 Minecraft dev runServer，等就绪后往 stdin 写命令（服务端控制台 = 允许的输入通道）
# 不碰键盘/鼠标，不做窗口标题匹配。
# 用法：powershell -ExecutionPolicy Bypass -File make-world-server.ps1 -ProjectDir <dir> -JavaHome <jdk> -Commands <file>
param(
    [Parameter(Mandatory = $true)][string]$ProjectDir,
    [Parameter(Mandatory = $true)][string]$JavaHome,
    [Parameter(Mandatory = $true)][string]$Commands,
    [int]$ReadyTimeoutSec = 300,
    [string]$LogOut = ""
)

$ErrorActionPreference = 'Continue'
if (-not $LogOut) { $LogOut = Join-Path $ProjectDir 'server-console.log' }

$psi = New-Object System.Diagnostics.ProcessStartInfo
$psi.FileName = 'cmd.exe'
$psi.Arguments = '/c gradlew.bat runServer --console=plain'
$psi.WorkingDirectory = $ProjectDir
$psi.UseShellExecute = $false
$psi.RedirectStandardInput = $true
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$psi.StandardOutputEncoding = [System.Text.Encoding]::UTF8
$psi.StandardErrorEncoding = [System.Text.Encoding]::UTF8

$env:JAVA_HOME = $JavaHome
$env:GRADLE_USER_HOME = 'C:\Users\hzy\.gradle'
$psi.EnvironmentVariables['JAVA_HOME'] = $JavaHome
$psi.EnvironmentVariables['GRADLE_USER_HOME'] = 'C:\Users\hzy\.gradle'

$all = New-Object System.Text.StringBuilder
$p = [System.Diagnostics.Process]::Start($psi)

# 异步收集输出（避免缓冲区满导致阻塞）
$outEvent = Register-ObjectEvent -InputObject $p -EventName OutputDataReceived -Action {
    if ($EventArgs.Data) { $Global:SrvTail = ($EventArgs.Data) }
} -SupportEvent
$script:srvTail = ''
$p.add_OutputDataReceived({ param($s, $e) if ($e.Data) { $script:srvTail = $e.Data; [void]$all.AppendLine($e.Data) } })
$p.add_ErrorDataReceived({ param($s, $e) if ($e.Data) { [void]$all.AppendLine('[ERR] ' + $e.Data) } })
$p.BeginOutputReadLine()
$p.BeginErrorReadLine()

$ready = $false
$sw = [System.Diagnostics.Stopwatch]::StartNew()
while ($sw.Elapsed.TotalSeconds -lt $ReadyTimeoutSec) {
    if ($p.HasExited) { Write-Output "SERVER_EXITED_EARLY exit=$($p.ExitCode)"; break }
    $txt = $all.ToString()
    if ($txt -match 'Done \([\d\.]+s\)!' -or $txt -match 'For help, type "help"') { $ready = $true; break }
    Start-Sleep -Milliseconds 1200
}

if (-not $ready) {
    Write-Output "NOT_READY after $ReadyTimeoutSec s"
    Write-Output "--- tail ---"
    ($all.ToString() -split "`n" | Select-Object -Last 25) -join "`n"
    try { $p.Kill() } catch {}
    Set-Content -Path $LogOut -Value $all.ToString() -Encoding UTF8
    exit 3
}

Write-Output "SERVER_READY after $([int]$sw.Elapsed.TotalSeconds)s"

# 逐条写命令
foreach ($line in (Get-Content $Commands)) {
    $cmd = $line.Trim()
    if (-not $cmd -or $cmd.StartsWith('#')) { continue }
    Write-Output "SEND> $cmd"
    $p.StandardInput.WriteLine($cmd)
    $p.StandardInput.Flush()
    Start-Sleep -Milliseconds 700
}

# 等 stop 生效
for ($i = 0; $i -lt 60; $i++) {
    if ($p.HasExited) { break }
    Start-Sleep -Milliseconds 1000
}
if (-not $p.HasExited) { try { $p.Kill() } catch {} ; Start-Sleep -Seconds 2 }

Set-Content -Path $LogOut -Value $all.ToString() -Encoding UTF8
Write-Output "DONE exited=$($p.HasExited) log=$LogOut"
Write-Output "--- tail ---"
($all.ToString() -split "`n" | Select-Object -Last 20) -join "`n"
