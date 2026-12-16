[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $JavaHome,
    [Parameter(Mandatory)][string] $PlatformJar,
    [Parameter(Mandatory)][string] $BuildTools,
    [Parameter(Mandatory)][string] $BuildDirectory
)

$ErrorActionPreference = 'Stop'
$source = $PSScriptRoot
$env:JAVA_HOME = (Resolve-Path -LiteralPath $JavaHome).Path
$env:Path = (Join-Path $env:JAVA_HOME 'bin') + ';' + $env:Path
$tools = (Resolve-Path -LiteralPath $BuildTools).Path
$platform = (Resolve-Path -LiteralPath $PlatformJar).Path
$build = (New-Item -ItemType Directory -Force -Path $BuildDirectory).FullName
$work = Join-Path $build ([Guid]::NewGuid().ToString('N'))
$classes = (New-Item -ItemType Directory -Path (Join-Path $work 'classes') -Force).FullName
$dex = (New-Item -ItemType Directory -Path (Join-Path $work 'dex') -Force).FullName
$resources = Join-Path $work 'resources.zip'
$bytecode = Join-Path $work 'classes.jar'
$unsigned = Join-Path $work 'unsigned.apk'
$aligned = Join-Path $work 'aligned.apk'
$signed = Join-Path $work 'signed.apk'
$output = Join-Path $source 'Adhoc Site Reports.apk'
$keystore = Join-Path $build 'adhoc-pilot.p12'

function Invoke-BuildTool($exe, [string[]] $arguments) {
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) { throw "$(Split-Path -Leaf $exe) exited with code $LASTEXITCODE." }
}

try {
    $aapt = Join-Path $tools 'aapt2.exe'
    Invoke-BuildTool $aapt @('compile', '--dir', (Join-Path $source 'res'), '-o', $resources)
    Invoke-BuildTool $aapt @('link', '-o', $unsigned, '-I', $platform, '--manifest',
        (Join-Path $source 'AndroidManifest.xml'), '-A', (Join-Path $source 'assets'), $resources)
    $files = @(Get-ChildItem -LiteralPath (Join-Path $source 'src') -Recurse -Filter '*.java' |
        Select-Object -ExpandProperty FullName)
    Invoke-BuildTool (Join-Path $env:JAVA_HOME 'bin/javac.exe') (@('--release', '8', '-encoding', 'UTF-8',
        '-classpath', $platform, '-d', $classes) + $files)
    $jar = Join-Path $env:JAVA_HOME 'bin/jar.exe'
    Invoke-BuildTool $jar @('--create', '--file', $bytecode, '-C', $classes, '.')
    Invoke-BuildTool (Join-Path $tools 'd8.bat') @('--release', '--min-api', '28', '--lib', $platform,
        '--output', $dex, $bytecode)
    Invoke-BuildTool $jar @('--update', '--file', $unsigned, '-C', $dex, 'classes.dex')
    Invoke-BuildTool (Join-Path $tools 'zipalign.exe') @('-f', '4', $unsigned, $aligned)
    if (-not (Test-Path -LiteralPath $keystore)) {
        Invoke-BuildTool (Join-Path $env:JAVA_HOME 'bin/keytool.exe') @('-genkeypair', '-storetype', 'PKCS12',
            '-keystore', $keystore, '-storepass', 'android', '-alias', 'adhoc-pilot', '-keyalg', 'RSA',
            '-keysize', '3072', '-validity', '3650', '-dname', 'CN=Adhoc Site Reports pilot')
    }
    $signer = Join-Path $tools 'apksigner.bat'
    Invoke-BuildTool $signer @('sign', '--ks', $keystore, '--ks-pass', 'pass:android', '--out', $signed, $aligned)
    Invoke-BuildTool $signer @('verify', '--verbose', $signed)
    Copy-Item -LiteralPath $signed -Destination $output -Force
    Write-Output $output
} finally {
    $resolved = (Resolve-Path -LiteralPath $work).Path
    if ($resolved -eq (Join-Path $build (Split-Path -Leaf $work))) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
