#Requires -Version 5.1
param(
    [ValidatePattern('^emulator-\d+$')]
    [string]$Serial,
    [string]$AdbPath,
    [switch]$Offline
)

$ErrorActionPreference = 'Stop'
$packageName = 'com.tommihirvonen.exifnotes.camerarestore'
$repoRoot = Split-Path -Parent $PSScriptRoot
$runningOnWindows = $PSVersionTable.PSEdition -eq 'Desktop' -or $IsWindows

if (-not $AdbPath) {
    if ($runningOnWindows) {
        $adbExecutable = 'adb.exe'
        $defaultSdk = if ($env:LOCALAPPDATA) { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
    } elseif ($IsMacOS) {
        $adbExecutable = 'adb'
        $defaultSdk = Join-Path $HOME 'Library/Android/sdk'
    } else {
        $adbExecutable = 'adb'
        $defaultSdk = Join-Path $HOME 'Android/Sdk'
    }

    $AdbPath = (Get-Command $adbExecutable -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1).Source
    foreach ($sdk in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, $defaultSdk)) {
        if ($AdbPath -or -not $sdk) { continue }
        $candidate = Join-Path $sdk "platform-tools/$adbExecutable"
        if (Test-Path -LiteralPath $candidate) { $AdbPath = $candidate }
    }
}
if (-not $AdbPath) { throw 'adb was not found. Set ANDROID_HOME or pass -AdbPath.' }
if (-not $Serial) {
    $emulators = @(& $AdbPath devices | ForEach-Object {
        if ($_ -match '^(emulator-\d+)\s+device$') { $Matches[1] }
    })
    if ($emulators.Count -ne 1) { throw 'Start one emulator or pass -Serial.' }
    $Serial = $emulators[0]
}

function Invoke-Adb {
    $output = & $AdbPath -s $Serial @args
    if ($LASTEXITCODE -ne 0) { throw "adb $($args -join ' ') failed (exit $LASTEXITCODE)." }
    $output
}

$dumpPath = "/data/local/tmp/exifnotes-camera-$([Guid]::NewGuid().ToString('N')).xml"
function Get-Ui {
    $dumpCommand = "rm -f $dumpPath; uiautomator dump $dumpPath >/dev/null 2>&1; " +
        "if test -s $dumpPath; then cat $dumpPath; fi"
    $tree = (Invoke-Adb shell $dumpCommand) -join "`n"
    if ($tree) { [xml]$tree }
}

function Get-Bounds($node) {
    if ($node.GetAttribute('bounds') -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') {
        throw 'UI element has no screen bounds.'
    }
    [int[]]$Matches[1..4]
}

function Wait-Ui([string]$Selector, [switch]$Scroll) {
    $deadline = (Get-Date).AddSeconds(30)
    do {
        $ui = Get-Ui
        if ($ui) {
            $node = $ui.SelectSingleNode($Selector)
            if ($node) { return $node }
            if ($Scroll) {
                $left, $top, $right, $bottom = Get-Bounds $ui.SelectSingleNode('/hierarchy/node')
                $x = [int](($left + $right) / 2)
                $height = $bottom - $top
                Invoke-Adb shell input swipe $x ([int]($top + $height * 0.88)) $x ([int]($top + $height * 0.30)) 450
            }
        }
        Start-Sleep -Milliseconds 250
    } while ((Get-Date) -lt $deadline)
    throw "Timed out waiting for $Selector."
}

function Tap-Node($node) {
    $left, $top, $right, $bottom = Get-Bounds $node
    Invoke-Adb shell input tap ([int](($left + $right) / 2)) ([int](($top + $bottom) / 2))
}

function Tap-Text([string]$Text, [switch]$Scroll) {
    Tap-Node (Wait-Ui "//node[@package='$packageName' and @text='$Text']" -Scroll:$Scroll)
}

function Tap-AddButton {
    # The floating add button is the rightmost clickable app node in the bottom part of these lists.
    $ui = Get-Ui
    $left, $top, $right, $bottom = Get-Bounds $ui.SelectSingleNode('/hierarchy/node')
    $nearBottom = $top + ($bottom - $top) * 0.75
    $button = $ui.SelectNodes("//node[@package='$packageName' and @clickable='true']") |
        Where-Object { (Get-Bounds $_)[1] -gt $nearBottom } |
        Sort-Object -Property { (Get-Bounds $_)[2] } -Descending | Select-Object -First 1
    if (-not $button) { throw 'Could not find the floating add button.' }
    Tap-Node $button
}

if ((Invoke-Adb get-state) -ne 'device') { throw "Emulator $Serial is unavailable." }
if (Invoke-Adb shell "pm path $packageName; true") {
    throw "The isolated test package $packageName is already installed. Use a clean emulator."
}

Push-Location $repoRoot
try {
    $gradleArgs = @('-I', (Join-Path $PSScriptRoot 'camera-process-death.init.gradle'), ':app:assembleDebug')
    if ($Offline) { $gradleArgs += '--offline' }
    if ($runningOnWindows) {
        & ./gradlew.bat @gradleArgs
    } else {
        & bash ./gradlew @gradleArgs
    }
    if ($LASTEXITCODE -ne 0) { throw "Debug APK build failed (exit $LASTEXITCODE)." }
} finally {
    Pop-Location
}
$apkDir = Join-Path $repoRoot 'app/build/outputs/apk/debug'
$apkInfo = Get-Content -Raw -LiteralPath (Join-Path $apkDir 'output-metadata.json') | ConvertFrom-Json
if ($apkInfo.applicationId -cne $packageName -or @($apkInfo.elements).Count -ne 1) {
    throw 'Expected a single APK for the isolated camera test package.'
}

$installed = $false
try {
    Invoke-Adb install (Join-Path $apkDir $apkInfo.elements[0].outputFile)
    $installed = $true
    Invoke-Adb shell am start -W -n "$packageName/com.tommihirvonen.exifnotes.MainActivity"

    $startup = "//node[@text='No rolls' or @text='Agree' or contains(@resource-id, ':id/permission_deny_button')]"
    for ($step = 0; $step -lt 4; $step++) {
        $node = Wait-Ui $startup
        if ($node.GetAttribute('text') -eq 'No rolls') { break }
        Tap-Node $node
    }
    $null = Wait-Ui "//node[@package='$packageName' and @text='No rolls']"
    Tap-AddButton
    Tap-Text 'Name'
    Invoke-Adb shell input text CameraRestoreTest
    Tap-Text 'Save'
    Tap-Text 'CameraRestoreTest'
    $null = Wait-Ui "//node[@package='$packageName' and @text='No added frames']"
    Tap-AddButton
    $null = Wait-Ui "//node[@package='$packageName' and @text='Add new frame']"
    Tap-Text 'Description/note' -Scroll
    Invoke-Adb shell input text ProcessDeathDraft
    $noteSelector = "//node[@package='$packageName' and @class='android.widget.EditText' and @text='ProcessDeathDraft']"
    $null = Wait-Ui $noteSelector
    Tap-Text 'Take new complementary picture' -Scroll

    $shutter = Wait-Ui "//node[@content-desc='Shutter']"
    $cameraPackage = $shutter.GetAttribute('package')
    $originalPid = Invoke-Adb shell "pidof $packageName; true"
    if (-not $originalPid) { throw 'Expected Exif Notes to be running before am kill.' }
    Invoke-Adb shell am kill $packageName
    $deadline = (Get-Date).AddSeconds(10)
    do {
        $oldProcess = Invoke-Adb shell "pidof $packageName; true"
        if (-not $oldProcess) { break }
        Start-Sleep -Milliseconds 250
    } while ((Get-Date) -lt $deadline)
    if ($oldProcess) { throw "Exif Notes PID $originalPid survived am kill." }
    Write-Host "Verified Exif Notes PID $originalPid exited while the camera was open."

    Tap-Node (Wait-Ui "//node[@package='$cameraPackage' and @content-desc='Shutter']")
    Tap-Node (Wait-Ui "//node[@package='$cameraPackage' and @content-desc='Done']")
    $null = Wait-Ui "//node[@package='$packageName' and @text='Add new frame']"
    $restoredPid = Invoke-Adb shell "pidof $packageName; true"
    if (-not $restoredPid -or $restoredPid -eq $originalPid) {
        throw 'Expected a new Exif Notes process after confirming the picture.'
    }
    $null = Wait-Ui $noteSelector -Scroll
    $optionsSelector = "//node[@package='$packageName' and @text='Options']"
    $null = Wait-Ui $optionsSelector -Scroll
    Tap-Text 'Save'

    $null = Wait-Ui "//node[@package='$packageName' and @text='ProcessDeathDraft' and @class='android.widget.TextView']"
    Tap-Node (Wait-Ui "//node[@package='$packageName' and @content-desc='Frame actions']")
    Tap-Text 'Edit'
    $null = Wait-Ui "//node[@package='$packageName' and @text='Edit frame #1']"
    $null = Wait-Ui $noteSelector -Scroll
    $null = Wait-Ui $optionsSelector -Scroll
    $picturesDir = "/sdcard/Android/data/$packageName/files/Pictures"
    $pictures = @(Invoke-Adb shell ls -1 $picturesDir)
    if ($pictures.Count -ne 1 -or $pictures[0] -notmatch '^[a-f0-9-]+\.jpg$') {
        throw 'Expected exactly one complementary JPEG after saving the frame.'
    }
    Invoke-Adb shell test -s "$picturesDir/$($pictures[0])"
    Write-Host "PASS: Exif Notes restarted as PID $restoredPid and saved the recovered note and photo."
} finally {
    try {
        Invoke-Adb shell rm -f $dumpPath
    } finally {
        if ($installed) { Invoke-Adb uninstall $packageName }
    }
}
