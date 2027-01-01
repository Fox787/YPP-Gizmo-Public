# Builds for the installed package, backs up its jars/settings, then updates only that client.
param(
    [Parameter(Mandatory = $true)][string]$AppDirectory,
    [string]$Jdk = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Program Files\Java\jdk-17' }),
    [ValidatePattern('^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*$')]
    [string]$PackageRoot,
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
if (!(Test-Path -LiteralPath (Join-Path $app 'getdown.txt'))) {
    throw 'Choose an existing Puzzle Pirates app folder containing getdown.txt.'
}
$hasInstalledJar = Test-Path -LiteralPath $installedJar
if (!$hasInstalledJar -and [string]::IsNullOrWhiteSpace($PackageRoot)) {
    throw 'Gizmo.jar is missing. Supply -PackageRoot only after verifying the package from this client''s installation history and saved preferences.'
}
$running = Get-CimInstance Win32_Process | Where-Object {
    $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
    $_.CommandLine.IndexOf($app, [StringComparison]::OrdinalIgnoreCase) -ge 0
}
if ($running) { throw 'Close this Puzzle Pirates client before installing so its jars and saved settings are not in use.' }

if ($hasInstalledJar) {
    $installedPackage = Get-GizmoPackage $installedJar
    if ($PackageRoot -and $PackageRoot -cne $installedPackage) {
        throw "Package mismatch: this client uses '$installedPackage'. Nothing installed."
    }
    $PackageRoot = $installedPackage
}
if (!$SkipBuild) {
    & (Join-Path $root 'build.ps1') -Jdk $Jdk -PackageRoot $packageRoot
}
$builtJar = Join-Path $root 'dist\Gizmo.jar'
if ((Get-GizmoPackage $builtJar) -cne $packageRoot) {
    throw "Package mismatch: the installed client uses '$packageRoot'. Rebuild for that package to preserve its preferences and saved reports. Nothing installed."
}
$launcher = [IO.Compression.ZipFile]::OpenRead($builtJar)
try {
    if (!$launcher.GetEntry($packageRoot.Replace('.', '/') + '/general/GizmoClientLauncher.class')) {
        throw 'The launcher package does not match the client. Nothing installed.'
    }
    $reader = [IO.StreamReader]::new($launcher.GetEntry('META-INF/MANIFEST.MF').Open())
    try { $manifestText = $reader.ReadToEnd() -replace '\r?\n ', '' } finally { $reader.Dispose() }
    if ($manifestText -notmatch '(?m)^Automatic-Module-Name: ypp\.gizmo\s*$' -or
        $manifestText -notmatch ('(?m)^Main-Class: ' + [regex]::Escape($packageRoot) + '\.general\.GizmoClientLauncher\s*$')) {
        throw 'The jar does not contain the embedded module launcher. Nothing installed.'
    }
} finally { $launcher.Dispose() }

$extra = Join-Path $app 'extra.txt'
$extraLines = @()
if (Test-Path -LiteralPath $extra) {
    # Keep other JVM options, ahead of the module handoff that terminates JVM option parsing.
    $extraLines = @(Get-Content -LiteralPath $extra | Where-Object {
        $gizmoAgent = $false
        if ($_ -match '^\s*-javaagent:("[^"]+"|[^=]+)(?:=.*)?\s*$') {
            $gizmoAgent = [IO.Path]::GetFileName($Matches[1].Trim().Trim('"')) -match '^Gizmo(?:Beta)?\.jar$'
        }
        !$gizmoAgent -and
        $_ -notmatch '^\s*--add-modules=ALL-DEFAULT\s*$' -and
        $_ -notmatch '^\s*--module-path=%APPDIR%/Gizmo\.jar\s*$' -and
        $_ -notmatch '^\s*--module=ypp\.gizmo\s*$'
    })
}
$extraLines += @('--add-modules=ALL-DEFAULT', '--module-path=%APPDIR%/Gizmo.jar', '--module=ypp.gizmo')

$backup = Join-Path $app ('gizmo-backups\' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
[IO.Directory]::CreateDirectory($backup) | Out-Null
foreach ($name in @('Gizmo.jar', 'GizmoClientLauncher.jar', 'extra.txt')) {
    if (Test-Path -LiteralPath (Join-Path $app $name)) {
        Copy-Item -LiteralPath (Join-Path $app $name) -Destination (Join-Path $backup $name)
        if ((Get-FileHash -LiteralPath (Join-Path $app $name)).Hash -ne
            (Get-FileHash -LiteralPath (Join-Path $backup $name)).Hash) { throw "Backup hash mismatch: $name" }
    }
}
# Windows Java Preferences escapes uppercase letters in node names with a preceding slash.
$encodedPackage = [regex]::Replace($packageRoot, '[A-Z]', { param($m) '/' + $m.Value }).Replace('.', '\')
$registryPath = 'Software\JavaSoft\Prefs\' + $encodedPackage + '\general'
if (Test-Path -LiteralPath ('HKCU:\' + $registryPath)) {
    & reg.exe export ('HKCU\' + $registryPath) (Join-Path $backup 'preferences.reg') /y | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not back up preferences. Nothing installed.' }
}
foreach ($name in @('Gizmo.jar')) {
    Copy-Item -LiteralPath (Join-Path $root ('dist\' + $name)) -Destination (Join-Path $app $name) -Force
    if ((Get-FileHash -LiteralPath (Join-Path $root ('dist\' + $name))).Hash -ne
        (Get-FileHash -LiteralPath (Join-Path $app $name)).Hash) { throw "Installed hash mismatch: $name" }
}
[IO.File]::WriteAllLines($extra, $extraLines, [Text.UTF8Encoding]::new($false))
if ([IO.File]::ReadAllText($extra) -cne ($extraLines -join [Environment]::NewLine) + [Environment]::NewLine) {
    throw 'Installed extra.txt did not match the prepared launcher settings.'
}
$oldLauncher = Join-Path $app 'GizmoClientLauncher.jar'
if (Test-Path -LiteralPath $oldLauncher) { Remove-Item -LiteralPath $oldLauncher }
Write-Output "Updated $app using package $packageRoot. Preferences were preserved. Backup: $backup"
