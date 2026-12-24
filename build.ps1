param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$BuildToolsVersion = '35.0.0',
    [switch]$Test
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { $Sdk = $env:ANDROID_SDK_ROOT }
if (!$Sdk -or !$env:JAVA_HOME) { throw 'Set ANDROID_HOME and JAVA_HOME first.' }
$buildTools = Join-Path $Sdk "build-tools\$BuildToolsVersion"
$platform = Join-Path $Sdk 'platforms\android-35\android.jar'
$java = Join-Path $env:JAVA_HOME 'bin'
$out = Join-Path $PSScriptRoot 'build'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$Apk = Join-Path $out 'Paginas-em-Dia-local.apk'
$jsoup = Join-Path $out 'jsoup-1.21.2.jar'
if (!(Test-Path -LiteralPath $jsoup)) {
    Invoke-WebRequest 'https://repo.maven.apache.org/maven2/org/jsoup/jsoup/1.21.2/jsoup-1.21.2.jar' -OutFile $jsoup
}
if ((Get-FileHash -LiteralPath $jsoup -Algorithm SHA256).Hash -ne 'F05496E255734759F0D4B5632DA7B24F81313147C78C69E90AD045D096191344') {
    throw "Unexpected jsoup checksum. Check $jsoup."
}
$classes = Join-Path $out 'classes'
$dex = Join-Path $out 'dex'
$src = Join-Path $PSScriptRoot 'src\main'
New-Item -ItemType Directory -Force -Path $out,$classes,$dex | Out-Null

function Run([string]$Tool, [string[]]$Arguments) {
    & $Tool @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Tool exited with code $LASTEXITCODE" }
}

$compiled = Join-Path $out 'resources.zip'
$base = Join-Path $out 'resources.apk'
$unsigned = Join-Path $out 'unsigned.apk'
$aligned = Join-Path $out 'aligned.apk'
$classesJar = Join-Path $out 'classes.jar'
$separator = [IO.Path]::PathSeparator
$sources = @(Get-ChildItem (Join-Path $src 'java') -Recurse -Filter '*.java' | ForEach-Object FullName)
Run (Join-Path $buildTools 'aapt2.exe') @('compile', '--dir', (Join-Path $src 'res'), '-o', $compiled)
Run (Join-Path $buildTools 'aapt2.exe') @('link', '-I', $platform, '--manifest', (Join-Path $src 'AndroidManifest.xml'),
    '-o', $base, $compiled)
Run (Join-Path $java 'javac.exe') (@('--release', '17', '-encoding', 'UTF-8',
    '-classpath', "$platform$separator$jsoup", '-d', $classes) + $sources)
Run (Join-Path $java 'jar.exe') @('--create', '--file', $classesJar, '-C', $classes, '.')
Run (Join-Path $buildTools 'd8.bat') @('--release', '--min-api', '26', '--lib', $platform, '--output', $dex, $classesJar, $jsoup)
@'
import pathlib, sys, zipfile
resources, destination, dexdir, jsoup = map(pathlib.Path, sys.argv[1:])
with zipfile.ZipFile(resources) as base, zipfile.ZipFile(destination, "w") as apk:
    for resource in base.infolist():
        apk.writestr(resource, base.read(resource))
    with zipfile.ZipFile(jsoup) as dependency:
        apk.writestr("assets/licenses/jsoup.txt", dependency.read("META-INF/jsoup/LICENSE"))
    for dex in sorted(dexdir.glob("classes*.dex")):
        apk.write(dex, dex.name, zipfile.ZIP_DEFLATED)
'@ | python - $base $unsigned $dex $jsoup
if ($LASTEXITCODE -ne 0) { throw "Archive assembly failed" }
Run (Join-Path $buildTools 'zipalign.exe') @('-f', '4', $unsigned, $aligned)
# Local development signing only. This key cannot update the official APK.
$keystore = Join-Path $out 'local-debug.p12'
if (!(Test-Path -LiteralPath $keystore)) {
    Run (Join-Path $java 'keytool.exe') @('-genkeypair', '-keystore', $keystore, '-storetype', 'PKCS12',
        '-alias', 'local', '-storepass', 'android', '-keyalg', 'RSA', '-keysize', '2048',
        '-validity', '10000', '-dname', 'CN=Android Debug')
}
Run (Join-Path $buildTools 'apksigner.bat') @('sign', '--ks', $keystore, '--ks-pass', 'pass:android',
    '--ks-key-alias', 'local', '--v4-signing-enabled', 'false', '--out', $Apk, $aligned)
Run (Join-Path $buildTools 'apksigner.bat') @('verify', '--verbose', $Apk)
Run (Join-Path $buildTools 'zipalign.exe') @('-c', '4', $Apk)
Get-Item -LiteralPath $Apk | Select-Object FullName, Length

if ($Test) {
    $tests = Join-Path $PSScriptRoot 'tests'
    $testOut = Join-Path $out 'tests'
    New-Item -ItemType Directory -Force -Path $testOut | Out-Null
    Run 'python' @((Join-Path $tests 'fixture_epub.py'))
    $cp = "$classes$separator$platform$separator$jsoup"
    Run (Join-Path $java 'javac.exe') @('--release', '17', '-encoding', 'UTF-8', '-classpath', $cp,
        '-d', $testOut, (Join-Path $tests 'ReaderVerify.java'))
    Run (Join-Path $java 'java.exe') @('-cp', "$testOut$separator$cp", 'br.com.paginasemdia.ReaderVerify', $tests)
}
