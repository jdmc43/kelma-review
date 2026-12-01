# Installs a Kelma Review MSI the way a learner does, then checks that it put
# a Start menu entry and a desktop shortcut in place and that the app starts and
# keeps running. Every Windows build from 1.0.19 to 1.0.28 installed without
# either shortcut and crashed on start; this keeps that from shipping again.
#
# Usage: pwsh scripts/smoke_windows_msi.ps1 <path to .msi>
param([Parameter(Mandatory = $true)][string]$Msi)
$ErrorActionPreference = 'Stop'
$log = Join-Path $PWD 'msi-install.log'
$install = Start-Process msiexec.exe -ArgumentList @('/i', "`"$((Resolve-Path $Msi).Path)`"", '/qn', '/l*v', "`"$log`"") -Wait -PassThru
if ($install.ExitCode -ne 0) { Get-Content $log -Tail 60; throw "msiexec exited with $($install.ExitCode)" }

$exe = Join-Path $env:ProgramFiles 'KelmaReview\KelmaReview.exe'
if (-not (Test-Path $exe)) { throw "not installed: $exe" }
$menu = Get-ChildItem "$env:ProgramData\Microsoft\Windows\Start Menu\Programs", "$env:APPDATA\Microsoft\Windows\Start Menu\Programs" -Recurse -Filter '*.lnk' -ErrorAction SilentlyContinue | Where-Object Name -match 'Kelma'
$desktop = Get-ChildItem "$env:PUBLIC\Desktop", ([Environment]::GetFolderPath('Desktop')) -Filter '*.lnk' -ErrorAction SilentlyContinue | Where-Object Name -match 'Kelma'
if (-not $menu) { throw 'no Start menu entry' }
if (-not $desktop) { throw 'no desktop shortcut' }
"Start menu: $($menu[0].FullName)"
"Desktop: $($desktop[0].FullName)"
if (Test-Path "$env:ProgramFiles\KelmaReview\runtime\bin\javafx") { throw 'the runtime carries its own JavaFX (see scripts/check_desktop_runtime_javafx.py)' }

$env:JAVA_TOOL_OPTIONS = "-XX:ErrorFile=$PWD\hs_err_smoke.log"
$app = Start-Process $exe -PassThru
$exited = $app.WaitForExit(45000)
Remove-Item Env:JAVA_TOOL_OPTIONS
if ($exited) {
  if (Test-Path "$PWD\hs_err_smoke.log") { Get-Content "$PWD\hs_err_smoke.log" -TotalCount 60 }
  throw "Kelma Review exited within 45 s (exit code $($app.ExitCode))"
}
"Kelma Review is running after 45 s (process $($app.Id))."
Stop-Process -Id $app.Id -Force
