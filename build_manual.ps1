param(
    [string]$Sdk = 'D:\Android\Sdk',
    [string]$Jdk = 'D:\Android\jdk\temurin17'
)

# Offline APK build without Gradle: aapt2 + javac + d8 + zipalign + apksigner.
$ErrorActionPreference = 'Stop'

$proj = $PSScriptRoot
$bt = Join-Path $Sdk 'build-tools\34.0.0'
$ajar = Join-Path $Sdk 'platforms\android-34\android.jar'
$bd = Join-Path $proj 'build-manual'
if (Test-Path $bd) { Remove-Item $bd -Recurse -Force }
New-Item -ItemType Directory -Force -Path "$bd\gen", "$bd\classes", "$bd\dex" | Out-Null

$manifest = Get-Content (Join-Path $proj 'app\src\main\AndroidManifest.xml') -Raw -Encoding UTF8
$manifest = $manifest -replace '<manifest xmlns:android="http://schemas.android.com/apk/res/android"',
    '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.teleprompter.app"'
Set-Content -Path "$bd\AndroidManifest.xml" -Value $manifest -Encoding UTF8

& "$bt\aapt2.exe" compile --dir "$proj\app\src\main\res" -o "$bd\res.zip"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

& "$bt\aapt2.exe" link -o "$bd\base-unsigned.apk" -I $ajar --manifest "$bd\AndroidManifest.xml" `
    --java "$bd\gen" --min-sdk-version 26 --target-sdk-version 34 `
    --version-code 6 --version-name 1.5.0 --auto-add-overlay "$bd\res.zip"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

$srcs = Get-ChildItem "$proj\app\src\main\java", "$bd\gen" -Recurse -Filter '*.java' |
    ForEach-Object { $_.FullName }
& "$Jdk\bin\javac.exe" -encoding UTF-8 --release 8 -classpath $ajar -Xlint:-options `
    -d "$bd\classes" @srcs
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

$env:JAVA_HOME = $Jdk
$env:PATH = "$Jdk\bin;$env:PATH"
& "$Jdk\bin\jar.exe" cf "$bd\classes.jar" -C "$bd\classes" .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }

& "$bt\d8.bat" --release --lib $ajar --min-api 26 --output "$bd\dex" "$bd\classes.jar"
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

@'
import shutil, sys, zipfile
base, dex, out = sys.argv[1], sys.argv[2], sys.argv[3]
shutil.copyfile(base, out)
with zipfile.ZipFile(out, "a") as z:
    z.write(dex, "classes.dex", compress_type=zipfile.ZIP_STORED)
'@ | Set-Content -Path "$bd\add_dex.py" -Encoding UTF8
python "$bd\add_dex.py" "$bd\base-unsigned.apk" "$bd\dex\classes.dex" "$bd\with-dex.apk"
if ($LASTEXITCODE -ne 0) { throw 'adding classes.dex failed' }

& "$bt\zipalign.exe" -f 4 "$bd\with-dex.apk" "$bd\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

$ksPropsFile = Join-Path $proj 'keystore.properties'
if (-not (Test-Path $ksPropsFile)) { throw 'Missing keystore.properties (not committed); create your own signing config.' }
$ksProps = @{}
Get-Content $ksPropsFile | ForEach-Object {
    if ($_ -match '^\s*([^#=]+)=(.*)$') { $ksProps[$matches[1].Trim()] = $matches[2].Trim() }
}
$ks = Join-Path $proj $ksProps['storeFile']
if (-not (Test-Path $ks)) { throw "Missing keystore: $ks" }
& "$bt\apksigner.bat" sign --ks $ks --ks-key-alias $ksProps['keyAlias'] `
    --ks-pass "pass:$($ksProps['storePassword'])" --key-pass "pass:$($ksProps['keyPassword'])" `
    --out "$bd\teleprompter-release.apk" "$bd\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

& "$bt\apksigner.bat" verify --verbose "$bd\teleprompter-release.apk"
if ($LASTEXITCODE -ne 0) { throw 'apksigner verify failed' }

$dist = Join-Path $proj 'dist'
New-Item -ItemType Directory -Force -Path $dist | Out-Null
$appName = ([char]0x63D0) + ([char]0x8BCD) + ([char]0x5668)
$final = Join-Path $dist ($appName + '-v1.5.0.apk')
Copy-Item "$bd\teleprompter-release.apk" $final -Force
Write-Host "APK: $final"
