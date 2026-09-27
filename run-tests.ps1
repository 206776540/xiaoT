# 小T记账 —— 一键构建 + 跑测试
#
# 用法：
#   .\run-tests.ps1              只跑单元测试
#   .\run-tests.ps1 -Build       编译 APK + 跑单元测试
#   .\run-tests.ps1 -Install     编译 + 测试 + 装到手机

param(
    [switch]$Build,
    [switch]$Install
)

$ErrorActionPreference = 'Continue'
$env:JAVA_HOME = "C:\Java\jdk17"
$env:ANDROID_HOME = "C:\Android\sdk"
$env:ANDROID_SDK_ROOT = "C:\Android\sdk"
$env:Path = "C:\Java\jdk17\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
$GRADLE = "C:\Gradle\gradle-8.9\bin\gradle.bat"

Set-Location "D:\XiaoTJizhang"

$tasks = @("testDebugUnitTest")
if ($Build -or $Install) { $tasks = @("assembleDebug") + $tasks }

Write-Host "=========== 开始: $($tasks -join ', ') ===========" -ForegroundColor Cyan
& $GRADLE --no-daemon @tasks 2>&1 | Select-String -Pattern "^e:|FAILED|BUILD |Task :app:test|Unresolved|error:|warning: " | ForEach-Object { $_.Line }
$code = $LASTEXITCODE
Write-Host "Gradle EXIT: $code" -ForegroundColor $(if ($code -eq 0) { "Green" } else { "Red" })

# ---- 汇总测试结果 ----
Write-Host ""
Write-Host "=========== 测试结果 ===========" -ForegroundColor Cyan
$files = Get-ChildItem "app\build\test-results\testDebugUnitTest\*.xml" -ErrorAction SilentlyContinue
$total = 0; $fail = 0; $err = 0; $skip = 0
foreach ($f in $files) {
    $doc = New-Object System.Xml.XmlDocument
    $doc.Load($f.FullName)
    $s = $doc.DocumentElement
    $t = [int]$s.GetAttribute('tests'); $fl = [int]$s.GetAttribute('failures')
    $e = [int]$s.GetAttribute('errors'); $sk = [int]$s.GetAttribute('skipped')
    $total += $t; $fail += $fl; $err += $e; $skip += $sk
    $mark = if ($fl -eq 0 -and $e -eq 0) { "[OK]" } else { "[FAIL]" }
    Write-Host ("{0} {1,-40} 用例 {2,3}  失败 {3}  错误 {4}  跳过 {5}" -f $mark, $s.GetAttribute('name'), $t, $fl, $e, $sk)
}
Write-Host "----------------------------------------------"
Write-Host "  总计: $total 个用例 | 失败 $fail | 错误 $err | 跳过 $skip"
if ($fail -eq 0 -and $err -eq 0 -and $total -gt 0) {
    Write-Host "  全部通过" -ForegroundColor Green
} else {
    Write-Host "  有失败！" -ForegroundColor Red
    exit 1
}

# ---- 装到手机 ----
if ($Install) {
    Write-Host ""
    Write-Host "=========== 安装到手机 ===========" -ForegroundColor Cyan
    $devices = & "$env:ANDROID_HOME\platform-tools\adb.exe" devices | Select-String "device$"
    if (-not $devices) {
        Write-Host "没检测到手机，跳过安装。请检查 USB 调试是否打开。" -ForegroundColor Yellow
        exit 2
    }
    & "$env:ANDROID_HOME\platform-tools\adb.exe" install -r "app\build\outputs\apk\debug\app-debug.apk"
}

# ---- 报告 APK ----
if ($Build -or $Install) {
    $apk = Get-Item "app\build\outputs\apk\debug\app-debug.apk" -ErrorAction SilentlyContinue
    if ($apk) {
        Write-Host ""
        Write-Host ("APK: {0}  ({1} MB)" -f $apk.FullName, [math]::Round($apk.Length / 1MB, 2)) -ForegroundColor Green
    }
}
