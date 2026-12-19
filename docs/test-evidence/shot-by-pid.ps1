# 按 PID 抓 Minecraft 窗口帧（PrintWindow PW_RENDERFULLCONTENT）
# 为什么按 PID：这台机器同时跑着多个版本客户端，按标题匹配会抓错窗口。
# 本脚本只读不注入（不碰键盘/鼠标），符合 t6 硬约束。
# 用法：powershell -ExecutionPolicy Bypass -File shot-by-pid.ps1 -Pid_ 143348 -Out D:\x.png
param(
    [Parameter(Mandatory = $true)][int]$Pid_,
    [Parameter(Mandatory = $true)][string]$Out
)

Add-Type -AssemblyName System.Drawing

$src = @'
using System;
using System.Runtime.InteropServices;

public class Shot {
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr hWnd, out RECT lpRect);
    [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr hwnd, IntPtr hdcBlt, uint nFlags);
    [DllImport("user32.dll")] public static extern bool ShowWindowAsync(IntPtr hWnd, int nCmdShow);
    [DllImport("user32.dll")] public static extern bool IsIconic(IntPtr hWnd);
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
}
'@
Add-Type -TypeDefinition $src -ReferencedAssemblies System.Drawing

$proc = Get-Process -Id $Pid_ -ErrorAction SilentlyContinue
if (-not $proc) { Write-Output "PID_NOT_FOUND $Pid_"; exit 2 }
$hwnd = $proc.MainWindowHandle
if ($hwnd -eq [IntPtr]::Zero) { Write-Output "PID_NO_MAINWINDOW $Pid_ (title: $($proc.MainWindowTitle))"; exit 3 }

if ([Shot]::IsIconic($hwnd)) { [void][Shot]::ShowWindowAsync($hwnd, 9) ; Start-Sleep -Milliseconds 500 }

$r = New-Object Shot+RECT
[void][Shot]::GetWindowRect($hwnd, [ref]$r)
$w = $r.Right - $r.Left
$h = $r.Bottom - $r.Top
if ($w -le 0 -or $h -le 0) { Write-Output "ZERO_SIZE ${w}x${h}"; exit 4 }

$bmp = New-Object System.Drawing.Bitmap $w, $h
$gfx = [System.Drawing.Graphics]::FromImage($bmp)
$hdc = $gfx.GetHdc()
$ok = [Shot]::PrintWindow($hwnd, $hdc, 2)   # PW_RENDERFULLCONTENT
$gfx.ReleaseHdc($hdc)
$gfx.Dispose()

$dir = Split-Path -Parent $Out
if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()

Write-Output ("OK out={0} size={1}x{2} printwindow={3} title='{4}'" -f $Out, $w, $h, $ok, $proc.MainWindowTitle)
