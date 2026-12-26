# Run from PowerShell on Windows after building the project. Only the isolated Gradle test
# worlds and local loopback endpoints are used. No profiles or game directories are required.
[CmdletBinding()]
param([switch]$Offline, [switch]$Gungnir, [switch]$Navigation, [switch]$Observation, [switch]$Capture, [switch]$High, [switch]$Light)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$wrapper = Join-Path $root 'gradlew.bat'
$build = Join-Path $root 'build'
$logs = Join-Path $build ('crew-check-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $logs | Out-Null
Write-Output "Crew check logs in $logs"
$common = @('--console=plain', '--warning-mode', 'fail', '--no-build-cache')
if ($Light) {
    if ($High -or $Observation -or $Navigation) { throw 'Use a separate run for the two-ship light check.' }
    $Navigation = $true
    $common += '-PcrewLight'
    if ($Capture) { $common += '-PtransitCapture' }
}
if ($High) {
    if ($Observation) { throw 'Use separate runs for the onboard and ground observer checks.' }
    $Navigation = $true
    $common += '-Pg51Crew'
}
if ($Observation) {
    $Navigation = $true
    $common += '-Pg5Witness'
    if ($Capture) { $common += '-PtransitCapture' }
}
if ($Navigation) {
    $Gungnir = $true
    $flightRun = [DateTime]::UtcNow.Ticks
    $common += "-Pg5Crew=$flightRun"
}
if ($Gungnir) { $common += '-Pg1Crew' }
if ($Offline) {
    $common += '--offline'
    $artifact = Join-Path $build 'moddev/artifacts/neoforge-21.1.248.jar'
    if (Test-Path -LiteralPath $artifact) { $common += @('-x', 'createMinecraftArtifacts') }
}

function Start-StarshipProbe([string]$Role, [string[]]$Tasks) {
    $log = Join-Path $logs "$Role.log"
    $err = Join-Path $logs "$Role.err"
    $process = Start-Process -FilePath $wrapper -WindowStyle Hidden -WorkingDirectory $root -PassThru -ArgumentList ($common + $Tasks) -RedirectStandardOutput $log -RedirectStandardError $err
    return [pscustomobject]@{ Role = $Role; Process = $process; Log = $log }
}

function Wait-StarshipMarker($Probe, [string]$Marker) {
    $deadline = [DateTime]::UtcNow.AddMinutes(6)
    do {
        if ((Test-Path -LiteralPath $Probe.Log) -and (Select-String -LiteralPath $Probe.Log -Pattern $Marker -Quiet)) { return }
        if ($Probe.Process.HasExited -or [DateTime]::UtcNow -gt $deadline) {
            throw "Did not see $Marker in $($Probe.Log)"
        }
        Start-Sleep -Milliseconds 300
    } while ($true)
}

# NeoGradle shares its generated client argument files between invocations. Starting the
# second JVM before the first consumed both files can silently assign the same user twice.
$server = Start-StarshipProbe 'server' @('-PserverSmoke=crew', 'runServer')
Wait-StarshipMarker $server '^G0 dedicated crew PORT [0-9]+'
$pilot = Start-StarshipProbe 'pilot' @('-Psmoke', '-Pg0=pilot', 'runClient')
Wait-StarshipMarker $pilot 'Setting user: G0Pilot'
$mate = Start-StarshipProbe 'mate' @('-Psmoke', '-Pg0=mate', 'runClient')
Wait-StarshipMarker $mate 'Setting user: G0Mate'
$failed = @()
foreach ($probe in @($server, $pilot, $mate)) {
    if (-not $probe.Process.WaitForExit(505000)) { throw "Timeout in $($probe.Log)" }
    $probe.Process.WaitForExit()
    $dir = if ($probe.Role -eq 'server') { 'server-crew' } else { 'smoke-' + $probe.Role }
    if ($Navigation -and $probe.Role -eq 'server') { $dir = "server-crew-g5-$flightRun" }
    elseif ($Gungnir) { $dir += '-g1' }
    $result = Join-Path $build "$dir/result.txt"
    if ($probe.Process.ExitCode -ne 0 -or !(Test-Path -LiteralPath $result) -or
        !((Get-Content -LiteralPath $result -Raw).StartsWith('PASS '))) {
        $failed += $probe.Log
    } else {
        Copy-Item -LiteralPath $result -Destination (Join-Path $logs "$($probe.Role).txt")
        if (-not $Gungnir -and $probe.Role -ne 'server') {
            Copy-Item -LiteralPath (Join-Path $build "$dir/positions.csv") -Destination (Join-Path $logs "$($probe.Role)-positions.csv")
        }
        if ($Light -and $probe.Role -ne 'server') {
            foreach ($name in @('light-pair.csv','light-frames.csv','light-video.csv','light_noon.png','light_night.png','light_bridge.png','light_split.png','light_shore.png')) {
                Copy-Item -LiteralPath (Join-Path $build "$dir/$name") -Destination (Join-Path $logs "$($probe.Role)-$name")
            }
        }
        if ($Observation) {
            Copy-Item -LiteralPath (Join-Path $build "$dir/witness.csv") -Destination (Join-Path $logs "$($probe.Role)-witness.csv")
        }
        Get-Content -LiteralPath $result
    }
}
if ($failed.Count -gt 0) { throw ('Failed probes ' + ($failed -join ', ')) }
if (-not $Gungnir) {
    Copy-Item -LiteralPath (Join-Path $build 'server-crew/link.csv') -Destination (Join-Path $logs 'link.csv')
}
