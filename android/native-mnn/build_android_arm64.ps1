param(
    [string]$MnnSourceDir = (Join-Path $PSScriptRoot "build\mnn-src"),
    [string]$BuildRoot = (Join-Path $PSScriptRoot "build\mnn-arm64"),
    [string]$NdkDir = $(if ($env:ANDROID_NDK_HOME) { $env:ANDROID_NDK_HOME } elseif ($env:ANDROID_NDK_ROOT) { $env:ANDROID_NDK_ROOT } else { "" }),
    [string]$CmakeDir = $(if ($env:ANDROID_CMAKE_BIN) { $env:ANDROID_CMAKE_BIN } else { "" })
)

$ErrorActionPreference = "Stop"

if (-not $NdkDir) {
    throw "Please provide -NdkDir or set ANDROID_NDK_HOME / ANDROID_NDK_ROOT."
}
if (-not $CmakeDir) {
    $cmakeCmd = Get-Command cmake -ErrorAction SilentlyContinue
    if ($cmakeCmd) {
        $CmakeDir = Split-Path -Parent $cmakeCmd.Source
    } else {
        throw "Please provide -CmakeDir or ensure cmake & ninja are in PATH."
    }
}

$cmake = Join-Path $CmakeDir "cmake.exe"
$ninja = Join-Path $CmakeDir "ninja.exe"
$toolchain = Join-Path $NdkDir "build\cmake\android.toolchain.cmake"
$llvmStrip = Join-Path $NdkDir "toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-strip.exe"
$llvmReadelf = Join-Path $NdkDir "toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
$libcxxShared = Join-Path $NdkDir "toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\aarch64-linux-android\libc++_shared.so"

$mnnBuildDir = Join-Path $BuildRoot "mnn"
$jniBuildDir = Join-Path $BuildRoot "jni"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$jniOutDir = Resolve-Path (Join-Path $scriptDir "..\app\src\main") | ForEach-Object { Join-Path $_.Path "jniLibs\arm64-v8a" }

New-Item -ItemType Directory -Force -Path $mnnBuildDir, $jniBuildDir, $jniOutDir | Out-Null

Write-Host "=== [1/3] Configuring & building libMNN.so (arm64-v8a, LLM+Vision+OpenCL+ARM82+16KB) ==="
& $cmake `
    -S $MnnSourceDir `
    -B $mnnBuildDir `
    -G Ninja `
    "-DCMAKE_MAKE_PROGRAM=$ninja" `
    "-DCMAKE_TOOLCHAIN_FILE=$toolchain" `
    -DCMAKE_BUILD_TYPE=Release `
    -DANDROID_ABI=arm64-v8a `
    -DANDROID_PLATFORM=android-26 `
    -DANDROID_STL=c++_shared `
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON `
    -DMNN_BUILD_SHARED_LIBS=ON `
    -DMNN_SEP_BUILD=OFF `
    -DMNN_BUILD_LLM=ON `
    -DLLM_SUPPORT_VISION=ON `
    -DLLM_LOG_TO_STRING=ON `
    -DLLM_SUPPORT_HTTP_RESOURCE=OFF `
    -DMNN_LLM_BUILD_DEMO=OFF `
    -DMNN_BUILD_OPENCV=ON `
    -DMNN_IMGCODECS=ON `
    -DMNN_OPENCL=ON `
    -DMNN_LOW_MEMORY=ON `
    -DMNN_ARM82=ON `
    -DMNN_SUPPORT_TRANSFORMER_FUSE=ON `
    -DMNN_USE_LOGCAT=ON `
    -DMNN_USE_SSE=OFF `
    -DMNN_BUILD_AUDIO=OFF `
    -DMNN_BUILD_DIFFUSION=OFF `
    -DMNN_BUILD_BENCHMARK=OFF `
    -DMNN_BUILD_TEST=OFF `
    -DMNN_BUILD_TOOLS=OFF `
    -DMNN_BUILD_DEMO=OFF `
    -DMNN_BUILD_CONVERTER=OFF `
    -DMNN_BUILD_FOR_ANDROID_COMMAND=ON `
    "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384"

if ($LASTEXITCODE -ne 0) { throw "CMake configure MNN failed with exit code $LASTEXITCODE" }

& $cmake --build $mnnBuildDir --target MNN --parallel
if ($LASTEXITCODE -ne 0) { throw "Ninja build MNN failed with exit code $LASTEXITCODE" }

$libMnnPath = Join-Path $mnnBuildDir "libMNN.so"
if (-not (Test-Path $libMnnPath)) { throw "libMNN.so not found at $libMnnPath" }

Write-Host "=== [2/3] Configuring & building libmnn_vlm_jni.so ==="
& $cmake `
    -S $scriptDir `
    -B $jniBuildDir `
    -G Ninja `
    "-DCMAKE_MAKE_PROGRAM=$ninja" `
    "-DCMAKE_TOOLCHAIN_FILE=$toolchain" `
    -DCMAKE_BUILD_TYPE=Release `
    -DANDROID_ABI=arm64-v8a `
    -DANDROID_PLATFORM=android-26 `
    -DANDROID_STL=c++_shared `
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON `
    "-DMNN_SOURCE_DIR=$MnnSourceDir" `
    "-DMNN_LIB_PATH=$libMnnPath"

if ($LASTEXITCODE -ne 0) { throw "CMake configure mnn_vlm_jni failed with exit code $LASTEXITCODE" }

& $cmake --build $jniBuildDir --target mnn_vlm_jni --parallel
if ($LASTEXITCODE -ne 0) { throw "Ninja build mnn_vlm_jni failed with exit code $LASTEXITCODE" }

$libJniPath = Join-Path $jniBuildDir "libmnn_vlm_jni.so"
if (-not (Test-Path $libJniPath)) { throw "libmnn_vlm_jni.so not found at $libJniPath" }

Write-Host "=== [3/3] Stripping & installing into $jniOutDir ==="
Copy-Item -Force $libMnnPath (Join-Path $jniOutDir "libMNN.so")
Copy-Item -Force $libJniPath (Join-Path $jniOutDir "libmnn_vlm_jni.so")
Copy-Item -Force $libcxxShared (Join-Path $jniOutDir "libc++_shared.so")

& $llvmStrip --strip-unneeded (Join-Path $jniOutDir "libMNN.so")
& $llvmStrip --strip-unneeded (Join-Path $jniOutDir "libmnn_vlm_jni.so")
& $llvmStrip --strip-unneeded (Join-Path $jniOutDir "libc++_shared.so")

Get-ChildItem $jniOutDir | ForEach-Object {
    $mb = [math]::Round($_.Length / 1MB, 2)
    Write-Host ("  {0,-24} {1,6} MB" -f $_.Name, $mb)
}

Write-Host "=== Verifying ELF headers (AArch64, NEEDED, 16KB align) ==="
foreach ($f in @("libMNN.so", "libmnn_vlm_jni.so", "libc++_shared.so")) {
    $full = Join-Path $jniOutDir $f
    Write-Host "--- $f ---"
    & $llvmReadelf -d $full | Select-String "NEEDED|SONAME"
    & $llvmReadelf -l $full | Select-String "LOAD"
}
Write-Host "DONE!"
