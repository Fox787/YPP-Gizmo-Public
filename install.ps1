# Builds for the installed package, backs up its jars/settings, then updates only that client.
param(
    [Parameter(Mandatory = $true)][string]$AppDirectory,
    [string]$Jdk = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Program Files\Java\jdk-17' }),
    [switch]$SkipBuild
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Get-GizmoPackage([string]$JarPath) {
    $archive = [IO.Compression.ZipFile]::OpenRead($JarPath)
    try {
        $entry = $archive.GetEntry('META-INF/MANIFEST.MF')
        if (!$entry) { throw "No manifest in $JarPath" }
        $reader = [IO.StreamReader]::new($entry.Open())
        try { $manifestText = $reader.ReadToEnd() -replace '\r?\n ', '' } finally { $reader.Dispose() }
        $match = [regex]::Match($manifestText, '(?m)^Premain-Class:\s*([A-Za-z_][A-Za-z0-9_.]*)\.general\.DRGizmoMain\s*$')
        if (!$match.Success) { throw "Unrecognised Gizmo package in $JarPath" }
        return $match.Groups[1].Value
    } finally { $archive.Dispose() }
}

$root = (Resolve-Path -LiteralPath $PSScriptRoot).Path
$app = (Resolve-Path -LiteralPath $AppDirectory).Path
$installedJar = Join-Path $app 'Gizmo.jar'
if (!(Test-Path -LiteralPath (Join-Path $app 'getdown.txt')) -or !(Test-Path -LiteralPath $installedJar)) {
    throw 'Choose an existing Puzzle Pirates app folder containing Gizmo.jar and getdown.txt.'
}
$running = Get-CimInstance Win32_Process | Where-Object {
    $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
    $_.CommandLine.IndexOf($app, [StringComparison]::OrdinalIgnoreCase) -ge 0
}
if ($running) { throw 'Close this Puzzle Pirates client before installing so its jars and saved settings are not in use.' }

$packageRoot = Get-GizmoPackage $installedJar
if (!$SkipBuild) {
    & (Join-Path $root 'build.ps1') -Jdk $Jdk -PackageRoot $packageRoot
}
$builtJar = Join-Path $root 'dist\Gizmo.jar'
$builtLauncher = Join-Path $root 'dist\GizmoClientLauncher.jar'
if ((Get-GizmoPackage $builtJar) -cne $packageRoot) {
    throw "Package mismatch: the installed client uses '$packageRoot'. Rebuild for that package to preserve its preferences and saved reports. Nothing installed."
}
$launcher = [IO.Compression.ZipFile]::OpenRead($builtLauncher)
try {
    if (!$launcher.GetEntry($packageRoot.Replace('.', '/') + '/general/GizmoClientLauncher.class')) {
        throw 'The launcher package does not match the client. Nothing installed.'
    }
} finally { $launcher.Dispose() }

$backup = Join-Path $app ('gizmo-backups\' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
[IO.Directory]::CreateDirectory($backup) | Out-Null
foreach ($name in @('Gizmo.jar', 'GizmoClientLauncher.jar')) {
    if (Test-Path -LiteralPath (Join-Path $app $name)) {
        Copy-Item -LiteralPath (Join-Path $app $name) -Destination (Join-Path $backup $name)
    }
}
# Windows Java Preferences escapes uppercase letters in node names with a preceding slash.
$encodedPackage = [regex]::Replace($packageRoot, '[A-Z]', { param($m) '/' + $m.Value }).Replace('.', '\')
$registryPath = 'Software\JavaSoft\Prefs\' + $encodedPackage + '\general'
if (Test-Path -LiteralPath ('HKCU:\' + $registryPath)) {
    & reg.exe export ('HKCU\' + $registryPath) (Join-Path $backup 'preferences.reg') /y | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not back up preferences. Nothing installed.' }
}
foreach ($name in @('Gizmo.jar', 'GizmoClientLauncher.jar')) {
    Copy-Item -LiteralPath (Join-Path $root ('dist\' + $name)) -Destination (Join-Path $app $name) -Force
    if ((Get-FileHash -LiteralPath (Join-Path $root ('dist\' + $name))).Hash -ne
        (Get-FileHash -LiteralPath (Join-Path $app $name)).Hash) { throw "Installed hash mismatch: $name" }
}
Write-Output "Updated $app using package $packageRoot. Preferences were preserved. Backup: $backup"
