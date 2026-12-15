$ErrorActionPreference = 'Stop'
# Run in rear-native after the Debug build. The executable and models are temporary.
$bin="$env:LOCALAPPDATA/Android/Sdk/ndk/28.0.13004108/toolchains/llvm/prebuilt/windows-x86_64/bin"; $env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/aarch64-linux-android35-clang.cmd"; 
tar -xf dist/StarRear-0.4.2.apk -C build lib/arm64-v8a/libLive2DCubismCoreJNI.so
if ($LASTEXITCODE) { throw 'Core extraction failed' }
Copy-Item build/lib/arm64-v8a/libLive2DCubismCoreJNI.so build/libLive2DCubismCoreJNI.so
cargo rustc --manifest-path checks/core/Cargo.toml --locked --release --target aarch64-linux-android -- -L native="$pwd/build" -C link-arg=-Wl,-z,max-page-size=16384
if ($LASTEXITCODE) { throw 'build failed' }
adb connect 192.168.5.25:5555 | Out-Null
$dir=(adb shell 'mktemp -d /data/local/tmp/rearcore.XXXXXX').Trim()
if($dir -notmatch '^/data/local/tmp/rearcore\.[a-zA-Z0-9]{6}$'){throw 'temp dir'}
try {
adb push build/libLive2DCubismCoreJNI.so checks/core/target/aarch64-linux-android/release/rear-core-check $dir
adb shell "chmod 700 $dir/rear-core-check"
foreach($name in @('anon-live_01','tomorin-live_01')){
adb push packs/$name/model.moc3 $dir
adb shell "cd $dir && LD_LIBRARY_PATH=. taskset 10 ./rear-core-check model.moc3" | Tee-Object -FilePath "build/$name-core.log"
if ($LASTEXITCODE) { throw "Core comparison failed for $name" }
}
} finally {adb shell "rm -f $dir/model.moc3 $dir/rear-core-check $dir/libLive2DCubismCoreJNI.so && rmdir $dir"}
