# LowCore Client Nuitka PowerShell Build Script (Universal Old-PC x86-64-v1 Compatible)
$ErrorActionPreference = "Stop"

if ($PSScriptRoot) {
    Set-Location $PSScriptRoot
}

Write-Host "=== Building LowCore Client v1.3.5 with Nuitka (Old-PC Compatible) ===" -ForegroundColor Cyan

# Enforce strict x86-64-v1 baseline (no AVX / AVX2 / FMA3 / SSE4.1 / SSE4.2 / BMI)
# so Intel Celeron N4000, Pentium, Core 2, and older CPUs do not crash with 0xC000001D!
$env:CFLAGS = "-march=x86-64 -mtune=generic -mno-sse4.1 -mno-sse4.2 -mno-popcnt -mno-avx -mno-avx2 -mno-fma -mno-bmi -mno-bmi2"
$env:CXXFLAGS = "-march=x86-64 -mtune=generic -mno-sse4.1 -mno-sse4.2 -mno-popcnt -mno-avx -mno-avx2 -mno-fma -mno-bmi -mno-bmi2"
$env:CCFLAGS = "-march=x86-64 -mtune=generic -mno-sse4.1 -mno-sse4.2 -mno-popcnt -mno-avx -mno-avx2 -mno-fma -mno-bmi -mno-bmi2"

$nuitkaArgs = @(
    "-m", "nuitka",
    "--standalone",
    "--mingw64",
    "--assume-yes-for-downloads",
    "--enable-plugin=pyqt6",
    "--include-package=core",
    "--include-package=ui",
    "--windows-console-mode=disable",
    "--output-filename=main.exe",
    "--output-dir=nuitka_dist",
    "--product-name=LowCore Client",
    "--file-description=LowCore Client",
    "--company-name=LowCore Studios",
    "--file-version=1.3.5.0",
    "--product-version=1.3.5.0"
)

if (Test-Path "assets/logo.ico") { $nuitkaArgs += "--windows-icon-from-ico=assets/logo.ico" }
if (Test-Path "assets") { $nuitkaArgs += "--include-data-dir=assets=assets" }
if (Test-Path "bundled") { $nuitkaArgs += "--include-data-dir=bundled=bundled" }
$nuitkaArgs += "main.py"

Write-Host "Running Nuitka..." -ForegroundColor Yellow
& python @nuitkaArgs
if ($LASTEXITCODE -ne 0) {
    Write-Error "Nuitka build failed with exit code $LASTEXITCODE"
    exit $LASTEXITCODE
}

# Bundle MSVC C++ 2015-2022 Redistributable DLLs required by PyQt6-Qt6 on clean/old Windows PCs
$builtDist = Get-ChildItem "nuitka_dist" -Directory -Filter "*.dist" | Select-Object -First 1
if (-not $builtDist) {
    Write-Error "Nuitka .dist output directory not found"
    exit 1
}

$pyRoot = Split-Path -Parent (Get-Command python).Source
$vcDlls = @("vcruntime140.dll", "vcruntime140_1.dll", "msvcp140.dll", "msvcp140_1.dll", "msvcp140_2.dll", "msvcp140_atomic_wait.dll", "concrt140.dll")
foreach ($dll in $vcDlls) {
    $dst = Join-Path $builtDist.FullName $dll
    if (-not (Test-Path $dst)) {
        $candPy = Join-Path $pyRoot $dll
        $candSys = Join-Path "$env:WINDIR\System32" $dll
        if (Test-Path $candPy) {
            Copy-Item -Force $candPy $dst
            Write-Host "Bundled $dll from Python directory" -ForegroundColor Green
        } elseif (Test-Path $candSys) {
            Copy-Item -Force $candSys $dst
            Write-Host "Bundled $dll from System32" -ForegroundColor Green
        }
    }
}

foreach ($req in @("main.exe", "Qt6Core.dll", "Qt6Gui.dll", "Qt6Widgets.dll")) {
    if (-not (Test-Path (Join-Path $builtDist.FullName $req))) {
        Write-Error "Missing required runtime binary in Windows dist: $req"
        exit 1
    }
}

Write-Host "Build complete! Output ready at $($builtDist.FullName)" -ForegroundColor Green
