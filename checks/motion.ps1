$ErrorActionPreference = 'Stop'
$jdk = "$env:JAVA_HOME/bin"
$sdk = "$env:LOCALAPPDATA/Android/Sdk"
$classes = "app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes"
$motion = "sdk/CubismSdkForJava-5-r.5/Framework/framework/src/main/java/com/live2d/sdk/cubism/framework/motion/CubismMotion.java"
$out = "build/motion-check"
New-Item -ItemType Directory -Force "$out/classes" | Out-Null
# Expose the original reference method in the isolated test dex only.
$source = [IO.File]::ReadAllText((Resolve-Path $motion))
$source = $source -replace 'private (float evaluateCurve|RearMotion rearMotion|CubismMotionData motionData)', '$1'
[IO.File]::WriteAllText("$pwd/$out/CubismMotion.java", $source)
& "$jdk/javac.exe" --release 11 -cp $classes -d "$out/classes" "$out/CubismMotion.java" checks/MotionCheck.java
if ($LASTEXITCODE) { throw 'javac failed' }
& "$jdk/jar.exe" cf "$out/check.jar" -C "$out/classes" .
& "$jdk/java.exe" -cp "$sdk/build-tools/36.1.0/lib/d8.jar" com.android.tools.r8.D8 --min-api 35 --lib "$sdk/platforms/android-36/android.jar" --classpath $classes --output "$out/check.zip" "$out/check.jar"
if ($LASTEXITCODE) { throw 'd8 failed' }
$apk = 'dist/StarRear-0.4.2.apk'
tar -xf $apk -C $out lib/arm64-v8a
adb connect 192.168.5.25:5555 | Out-Null
$dir=(adb shell 'mktemp -d /data/local/tmp/rearmotion.XXXXXX').Trim()
if($dir -notmatch '^/data/local/tmp/rearmotion\.[a-zA-Z0-9]{6}$'){throw 'temp dir'}
try {
    adb push "$out/check.zip" $apk "$out/lib/arm64-v8a/librear_live2d.so" "$out/lib/arm64-v8a/libLive2DCubismCoreJNI.so" $dir
    adb push packs/anon-live_01/motions "$dir/anon"
    adb push packs/tomorin-live_01/motions "$dir/tomorin"
    adb shell "cd $dir && chmod 444 check.zip StarRear-0.4.2.apk && LD_LIBRARY_PATH=$dir CLASSPATH=check.zip:StarRear-0.4.2.apk dalvikvm -Djava.library.path=$dir com.live2d.sdk.cubism.framework.motion.MotionCheck anon tomorin"
    if ($LASTEXITCODE) { throw 'comparison failed' }
} finally {
    adb shell "rm -f $dir/anon/*.json $dir/tomorin/*.json $dir/check.zip $dir/StarRear-0.4.2.apk $dir/librear_live2d.so $dir/libLive2DCubismCoreJNI.so && rmdir $dir/anon $dir/tomorin $dir"
}
