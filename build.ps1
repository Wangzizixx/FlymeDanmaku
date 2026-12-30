param(
    [string]$Jdk = $env:JAVA_HOME,
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$BuildToolsVersion = '36.0.0',
    [string]$Platform = 'android-36'
)
$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($Jdk)) { throw '请先设置 JAVA_HOME，或传入 -Jdk <JDK 17 目录>' }
if ([string]::IsNullOrWhiteSpace($Sdk)) { throw '请先设置 ANDROID_HOME，或传入 -Sdk <Android SDK 目录>' }

$proj = Split-Path -Parent $MyInvocation.MyCommand.Path
$build = Join-Path $proj 'build'
$dist = Join-Path $proj 'dist'
New-Item -ItemType Directory -Force -Path $build,$dist | Out-Null

$aapt2 = Join-Path $Sdk "build-tools\$BuildToolsVersion\aapt2.exe"
$d8 = Join-Path $Sdk "build-tools\$BuildToolsVersion\d8.bat"
$zipalign = Join-Path $Sdk "build-tools\$BuildToolsVersion\zipalign.exe"
$apksigner = Join-Path $Sdk "build-tools\$BuildToolsVersion\apksigner.bat"
$androidJar = Join-Path $Sdk "platforms\$Platform\android.jar"
$javac = Join-Path $Jdk 'bin\javac.exe'
$keytool = Join-Path $Jdk 'bin\keytool.exe'
foreach ($p in @($aapt2,$d8,$zipalign,$apksigner,$androidJar,$javac,$keytool)) { if (-not (Test-Path $p)) { throw "Missing: $p" } }
$env:JAVA_HOME = $Jdk
$env:PATH = "$Jdk\bin;$env:PATH"

Write-Host '[1/7] aapt2 compile resources'
$resZip = Join-Path $build 'res.zip'
& $aapt2 compile --dir (Join-Path $proj 'res') -o $resZip
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '[2/7] aapt2 link'
$baseApk = Join-Path $build 'base.apk'
& $aapt2 link -o $baseApk -I $androidJar --manifest (Join-Path $proj 'AndroidManifest.xml') -A (Join-Path $proj 'assets') --min-sdk-version 31 --target-sdk-version 36 $resZip
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '[3/7] compile Java sources + Xposed API stubs'
$classes = Join-Path $build 'classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$sources = @()
$sources += Get-ChildItem (Join-Path $proj 'src'),(Join-Path $proj 'stubs') -Recurse -Filter '*.java' | ForEach-Object { '"' + ($_.FullName -replace '\\','/') + '"' }
$argFile = Join-Path $build 'sources.txt'
$sources | Set-Content -Path $argFile -Encoding ASCII
& $javac -encoding UTF-8 -source 11 -target 11 -Xlint:none -classpath $androidJar -d $classes "@$argFile"
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host '[4/7] dex with d8'
$dexDir = Join-Path $build 'dex'
New-Item -ItemType Directory -Force -Path $dexDir | Out-Null
$classFiles = Get-ChildItem $classes -Recurse -Filter '*.class' | Where-Object { $_.FullName -notmatch '\\de\\robv\\android\\xposed\\' } | ForEach-Object { $_.FullName }
& $d8 --release --lib $androidJar --min-api 31 --output $dexDir @classFiles
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Host '[5/7] add classes.dex into APK'
$unsigned = Join-Path $build 'unsigned.apk'
Copy-Item $baseApk $unsigned -Force
python (Join-Path $proj 'scripts\add_dex.py') $unsigned (Join-Path $dexDir 'classes.dex')
if ($LASTEXITCODE -ne 0) { throw 'add dex failed' }
& $zipalign -f -p 4 $unsigned (Join-Path $build 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Host '[6/7] sign APK'
$ks = Join-Path $proj 'debug.keystore'
if (-not (Test-Path $ks)) {
    & $keytool -genkeypair -keystore $ks -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=FlymeDanmaku Debug,O=Local,C=CN' | Out-Null
}
$outApk = Join-Path $dist 'FlymeDanmaku-v2.0.apk'
& $apksigner sign --ks $ks --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out $outApk (Join-Path $build 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'apksigner sign failed' }

Write-Host '[7/7] verify'
& $apksigner verify --verbose --print-certs $outApk
Write-Host "BUILT: $outApk"
Get-Item $outApk | Select-Object FullName,Length | Format-List
