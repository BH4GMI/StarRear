param([switch]$Offline, [switch]$Release)
$ErrorActionPreference = 'Stop'
$previousJava = $env:JAVA_HOME
$previousAndroid = $env:ANDROID_HOME
Push-Location $PSScriptRoot
try {
    if (-not $env:JAVA_HOME -or -not (Test-Path $env:JAVA_HOME)) {
        $candidates = @(
            'C:\Program Files\Java\jdk-21.0.10',
            'C:\Program Files\Java\latest\jdk-21',
            'C:\Program Files\Android\Android Studio\jbr'
        )
        foreach ($c in $candidates) {
            if (Test-Path (Join-Path $c 'bin\java.exe')) { $env:JAVA_HOME = $c; break }
        }
    }
    if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
    $taskGradle = (Get-Command gradle -ErrorAction Stop).Source
    $gradleTask = if ($Release) { ':app:assembleRelease' } else { ':app:assembleDebug' }
    $taskArgs = @('--no-daemon', $gradleTask)
    if ($Offline) { $taskArgs = @('--offline') + $taskArgs }
    & $taskGradle @taskArgs
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed: $LASTEXITCODE" }
    New-Item -ItemType Directory -Force -Path 'dist' | Out-Null
    if ($Release) {
        $srcApk = 'app\build\outputs\apk\release\app-release.apk'
        $dstApk = 'dist\RearNative-0.4.0-release.apk'
    } else {
        $srcApk = 'app\build\outputs\apk\debug\app-debug.apk'
        $dstApk = 'dist\RearNative-0.4.0.apk'
    }
    Copy-Item -LiteralPath $srcApk -Destination $dstApk -Force
    Get-FileHash -Algorithm SHA256 -LiteralPath $dstApk
} finally {
    $env:JAVA_HOME = $previousJava
    $env:ANDROID_HOME = $previousAndroid
    Pop-Location
}
