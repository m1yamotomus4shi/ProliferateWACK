# Proliferate fork: makes the Windows installer from the app that tools\package-app.ps1 built. GPL-3.0-or-later.
# Usage:  powershell -ExecutionPolicy Bypass -File tools\make-installer.ps1 [-App dist\Proliferate] [-OutDir dist\release]
# Needs Inno Setup 7 (https://jrsoftware.org/isdl.php). It is looked for in $env:INNO_SETUP, in
# %USERPROFILE%\.proliferate-tools\inno-setup (a portable copy: its installer with /PORTABLE=1), and where it installs itself.
param([string]$App = "", [string]$OutDir = "")
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$App = if ($App) { [IO.Path]::GetFullPath([IO.Path]::Combine((Get-Location).Path, $App)) } else { Join-Path $root "dist\Proliferate" }
$OutDir = if ($OutDir) { [IO.Path]::GetFullPath([IO.Path]::Combine((Get-Location).Path, $OutDir)) } else { Join-Path $root "dist\release" }
foreach ($need in "Proliferate.exe", "app\bridge.jar", "runtime\bin\java.exe", "home\web", "home\forge-run\res\cardsfolder\cardsfolder.zip") {
    if (-not (Test-Path (Join-Path $App $need))) { throw "$App is not a finished app ($need is missing). Run tools\package-app.ps1 -Friends -Zip first." }
}
$iscc = @("$env:INNO_SETUP", "$env:USERPROFILE\.proliferate-tools\inno-setup", "$env:ProgramFiles\Inno Setup 7", "${env:ProgramFiles(x86)}\Inno Setup 7") |
    Where-Object { $_ } | ForEach-Object { Join-Path $_ "ISCC.exe" } | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $iscc) { throw "Inno Setup 7 was not found. Get it from https://jrsoftware.org/isdl.php, or set INNO_SETUP to its folder." }
$version = (Get-Content (Join-Path $root "version.txt") -Raw).Trim()
$repo = ((Get-Content (Join-Path $root "release.properties") | Where-Object { $_ -match '^\s*repo\s*=' } | Select-Object -First 1) -replace '^\s*repo\s*=\s*', '').Trim()
New-Item -ItemType Directory -Force $OutDir | Out-Null
$t = [Diagnostics.Stopwatch]::StartNew()
& $iscc /Qp "/DAppVersion=$version" "/DRepo=$repo" "/DRoot=$root" "/DApp=$App" "/DOutDir=$OutDir" (Join-Path $PSScriptRoot "installer.iss")
if ($LASTEXITCODE) { throw "Inno Setup failed (exit code $LASTEXITCODE)" }
$exe = Get-Item (Join-Path $OutDir "Nenuco The Gathering-$version.exe")
"{0}  {1} MB in {2} s  SHA256 {3}" -f $exe.Name, [math]::Round($exe.Length / 1MB), [int]$t.Elapsed.TotalSeconds, (Get-FileHash $exe.FullName).Hash
