# The only remote files are the generated chart and the temporary probe JAR.
param(
    [string]$Serial,
    [string]$Sdk = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$project = Split-Path -Parent $PSScriptRoot
if (-not $Sdk) { $Sdk = $env:ANDROID_SDK_ROOT }
if (-not $Sdk -and (Test-Path -LiteralPath "$project\local.properties")) {
    $line = Get-Content -LiteralPath "$project\local.properties" | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
    if ($line) { $Sdk = $line.Substring(8).Replace('\:',':').Replace('\\','\') }
}
if (-not $Sdk) { throw 'Please set ANDROID_HOME or pass -Sdk with the Android SDK path.' }
$tools = Join-Path $Sdk 'build-tools\36.0.0'
$platform = Join-Path $Sdk 'platforms\android-37.0\android.jar'
$compiled = Join-Path $project 'app\build\intermediates\javac\release\compileReleaseJavaWithJavac\classes'
$shader = Join-Path $compiled 'io\github\fallmoonxd\bilihdr10\PqShader.class'
if (!(Test-Path -LiteralPath $shader)) { throw 'Build :app:assembleRelease first.' }
$dst = Join-Path $project 'build\pq-verify'
[void](New-Item -ItemType Directory -Path $dst -Force)
$device = @()
if ($Serial) { $device = @('-s',$Serial) }
if ((adb @device get-state) -ne 'device') { throw 'A single authorized Android device is required.' }
python -B -X utf8 "$PSScriptRoot\chart.py" --make "$dst\chart.mp4"
javac --release 17 -encoding UTF-8 -classpath "$platform;$compiled" -d $dst "$PSScriptRoot\Probe.java"
java -cp "$tools\lib\d8.jar" com.android.tools.r8.D8 --min-api 33 --lib $platform --output "$dst\gpucheck.jar" "$dst\io\github\fallmoonxd\bilihdr10\Probe.class" $shader
$base = '/data/local/tmp/bilipq-' + [guid]::NewGuid().ToString('N')
try {
    adb @device push "$dst\gpucheck.jar" "$base.jar"
    adb @device push "$dst\chart.mp4" "$base.mp4"
    $lines = adb @device shell "chmod 444 $base.jar && CLASSPATH=$base.jar app_process /system/bin io.github.fallmoonxd.bilihdr10.Probe $base.mp4"
    $lines | Where-Object { $_ -notmatch '^SAMPLES ' } | Write-Output
    $sample = $lines | Where-Object { $_ -match '^SAMPLES ' } | Select-Object -First 1
    if (!$sample) { throw 'Probe did not produce any samples.' }
    Set-Content -LiteralPath "$dst\gpu.json" -Value ($sample -replace '^SAMPLES ','') -Encoding utf8
} finally {
    adb @device shell "rm -f $base.jar $base.mp4"
}
python -B -X utf8 "$PSScriptRoot\chart.py" --compare "$dst\gpu.json"
