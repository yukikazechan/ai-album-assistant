param(
    [string[]]$Targets = @("aarch64-linux-android", "armv7-linux-androideabi", "x86_64-linux-android"),
    [string]$NdkDir = $(if ($env:ANDROID_NDK_HOME) { $env:ANDROID_NDK_HOME } elseif ($env:ANDROID_NDK_ROOT) { $env:ANDROID_NDK_ROOT } else { "" }),
    [int]$ApiLevel = 26
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$jniBase = Resolve-Path (Join-Path $scriptDir "..\app\src\main\jniLibs") | Select-Object -ExpandProperty Path

# Resolve NDK toolchain directory automatically if provided via env or parameter
$llvmBin = $null
if ($NdkDir -and (Test-Path $NdkDir)) {
    $hostTag = if ($IsWindows -or $env:OS -eq "Windows_NT") { "windows-x86_64" } elseif ($IsMacOS) { "darwin-x86_64" } else { "linux-x86_64" }
    $candidateBin = Join-Path $NdkDir "toolchains\llvm\prebuilt\$hostTag\bin"
    if (Test-Path $candidateBin) {
        $llvmBin = $candidateBin
    }
}

$readelf = if ($llvmBin) { Join-Path $llvmBin "llvm-readelf.exe" } else { $null }

$abiMap = @{
    "aarch64-linux-android"    = "arm64-v8a"
    "armv7-linux-androideabi"  = "armeabi-v7a"
    "x86_64-linux-android"     = "x86_64"
}

$linkerPrefixMap = @{
    "aarch64-linux-android"    = "aarch64-linux-android"
    "armv7-linux-androideabi"  = "armv7a-linux-androideabi"
    "x86_64-linux-android"     = "x86_64-linux-android"
}

Push-Location $scriptDir
try {
    foreach ($t in $Targets) {
        $abi = $abiMap[$t]
        $envKey = $t.ToUpper().Replace("-", "_")
        if ($llvmBin) {
            $prefix = $linkerPrefixMap[$t]
            $ext = if ($IsWindows -or $env:OS -eq "Windows_NT") { ".cmd" } else { "" }
            $linkerPath = Join-Path $llvmBin "${prefix}${ApiLevel}-clang${ext}"
            if (Test-Path $linkerPath) {
                Set-Item -Path "Env:CARGO_TARGET_${envKey}_LINKER" -Value $linkerPath
            }
            if (-not (Get-Item -Path "Env:CARGO_TARGET_${envKey}_RUSTFLAGS" -ErrorAction SilentlyContinue)) {
                Set-Item -Path "Env:CARGO_TARGET_${envKey}_RUSTFLAGS" -Value "-C link-arg=-Wl,-z,max-page-size=16384"
            }
        }

        Write-Host "=== Building rust_album_core for $t ($abi) ==="
        cargo build --release --target $t
        if ($LASTEXITCODE -ne 0) { throw "cargo build failed for $t" }

        $srcSo = Join-Path $scriptDir "target\$t\release\librust_album_core.so"
        if (-not (Test-Path $srcSo)) { throw "Missing built library: $srcSo" }

        $dstDir = Join-Path $jniBase $abi
        New-Item -ItemType Directory -Force -Path $dstDir | Out-Null
        $dstSo = Join-Path $dstDir "librust_album_core.so"
        Copy-Item -Force $srcSo $dstSo

        $mb = [math]::Round((Get-Item $dstSo).Length / 1MB, 2)
        Write-Host "  Installed $abi/librust_album_core.so ($mb MB)"
        if ($readelf -and (Test-Path $readelf)) {
            & $readelf -l $dstSo | Select-String "LOAD" | Select-Object -First 4
        }
    }
    Write-Host "=== All Android Rust targets built successfully! ==="
} finally {
    Pop-Location
}
