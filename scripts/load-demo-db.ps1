#Requires -Version 7.0
param(
    [switch]$SkipBuild,
    [switch]$PushOnly,
    [string]$Serial,
    [switch]$IncludeOrphanFrame,
    [switch]$GenerateOnly
)

$ErrorActionPreference = "Stop"

if ($GenerateOnly -and $PushOnly) {
    throw "Choose either -GenerateOnly or -PushOnly."
}

$packageName = "com.tommihirvonen.exifnotes"
$mainActivity = "$packageName/.MainActivity"
$repoRoot = Split-Path -Parent $PSScriptRoot
$dbPath = Join-Path $repoRoot "data/build/demo/exifnotes-demo.db"
$databasePaths = @($dbPath)
if ($IncludeOrphanFrame) {
    $databasePaths += Join-Path $repoRoot "data/build/demo/exifnotes-demo-orphan-frame.db"
}
$picturesDir = Join-Path $repoRoot "demo/pictures"
$picturesZipPath = Join-Path $repoRoot "data/build/demo/exifnotes-demo-pictures.zip"

if (-not $SkipBuild) {
    Write-Host "Generating demo database..."
    $gradleArgs = @(":data:generateDemoDatabase")
    if ($IncludeOrphanFrame) {
        $gradleArgs += "-Pexifnotes.demo.includeOrphanFrame=true"
    }
    Push-Location $repoRoot
    try {
        if ($IsWindows) {
            & ./gradlew.bat @gradleArgs
        } else {
            & bash ./gradlew @gradleArgs
        }
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle task :data:generateDemoDatabase failed with exit code $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }
}

foreach ($databasePath in $databasePaths) {
    if (-not (Test-Path -LiteralPath $databasePath -PathType Leaf)) {
        throw "Demo database not found at '$databasePath'. Run without -SkipBuild to generate it."
    }
}

if ($GenerateOnly) {
    exit 0
}

function Resolve-AdbPath {
    param([string]$RepoRoot)

    $adbExecutable = if ($IsWindows) { "adb.exe" } else { "adb" }
    $fromPath = Get-Command $adbExecutable -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($fromPath) {
        return $fromPath.Source
    }

    $sdkCandidates = New-Object System.Collections.Generic.List[string]
    if ($env:ANDROID_HOME) { $sdkCandidates.Add($env:ANDROID_HOME) }
    if ($env:ANDROID_SDK_ROOT) { $sdkCandidates.Add($env:ANDROID_SDK_ROOT) }

    $localPropsPath = Join-Path $RepoRoot "local.properties"
    if (Test-Path -LiteralPath $localPropsPath -PathType Leaf) {
        $sdkLine = Get-Content -LiteralPath $localPropsPath | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
        if ($sdkLine) {
            $rawDir = $sdkLine -replace '^sdk\.dir=', ''
            $unescaped = $rawDir -replace '\\:', ':' -replace '\\\\', '\'
            $sdkCandidates.Add($unescaped.Trim())
        }
    }

    if ($IsWindows) {
        if ($env:LOCALAPPDATA) {
            $sdkCandidates.Add((Join-Path $env:LOCALAPPDATA "Android/Sdk"))
        }
    } elseif ($IsMacOS) {
        $sdkCandidates.Add((Join-Path $HOME "Library/Android/sdk"))
    } else {
        $sdkCandidates.Add((Join-Path $HOME "Android/Sdk"))
    }

    foreach ($sdk in ($sdkCandidates | Select-Object -Unique)) {
        $candidate = Join-Path $sdk "platform-tools/$adbExecutable"
        if (Test-Path -LiteralPath $candidate -PathType Leaf) {
            return $candidate
        }
    }

    throw "adb was not found on PATH, ANDROID_HOME, ANDROID_SDK_ROOT, local.properties (sdk.dir), or default Android SDK path."
}

$adbPath = Resolve-AdbPath -RepoRoot $repoRoot

$adbArgs = @()
if ($Serial) {
    $adbArgs += @("-s", $Serial)
}

$devicesOutput = & $adbPath devices
if ($LASTEXITCODE -ne 0) { throw "adb devices failed." }
$devicePattern = if ($Serial) { '^{0}\tdevice$' -f [regex]::Escape($Serial) } else { '\tdevice$' }
$connected = $devicesOutput | Select-String -Pattern $devicePattern -CaseSensitive
if (-not $connected) {
    throw "No connected Android emulator or device found. Start an emulator or pass -Serial <id>."
}

if ($PushOnly) {
    foreach ($databasePath in $databasePaths) {
        $targetPath = "/sdcard/Download/$(Split-Path -Leaf $databasePath)"
        Write-Host "Pushing demo database to $targetPath..."
        & $adbPath @adbArgs push $databasePath $targetPath
        if ($LASTEXITCODE -ne 0) { throw "adb push of '$databasePath' failed." }
    }

    if (Test-Path -LiteralPath $picturesDir -PathType Container) {
        $jpgs = Get-ChildItem -LiteralPath $picturesDir -Filter *.jpg -File
        if ($jpgs.Count -gt 0) {
            Compress-Archive -LiteralPath $jpgs.FullName -DestinationPath $picturesZipPath -Force
            $targetZip = "/sdcard/Download/exifnotes-demo-pictures.zip"
            Write-Host "Pushing demo complementary pictures zip to $targetZip..."
            & $adbPath @adbArgs push $picturesZipPath $targetZip
            if ($LASTEXITCODE -ne 0) { throw "adb push of pictures zip failed." }
        }
    }

    Write-Host ""
    Write-Host "Done! Open Exif Notes -> Settings:"
    Write-Host "  1. Import database -> select exifnotes-demo.db from Downloads."
    Write-Host "  2. Import complementary pictures -> select exifnotes-demo-pictures.zip from Downloads."
    exit 0
}

Write-Host "Replacing app database for $packageName (debuggable build required)..."
& $adbPath @adbArgs shell am force-stop $packageName
if ($LASTEXITCODE -ne 0) { throw "Failed to stop $packageName." }

& $adbPath @adbArgs push $dbPath /data/local/tmp/filmnotes.db
if ($LASTEXITCODE -ne 0) { throw "Failed to push demo database to /data/local/tmp/." }

$copyCmd = "run-as $packageName sh -c 'mkdir -p databases && rm -f databases/filmnotes.db-wal databases/filmnotes.db-shm databases/filmnotes.db-journal && cp /data/local/tmp/filmnotes.db databases/filmnotes.db'"
& $adbPath @adbArgs shell $copyCmd
if ($LASTEXITCODE -ne 0) {
    & $adbPath @adbArgs shell rm -f /data/local/tmp/filmnotes.db | Out-Null
    throw "Failed to copy database using run-as. Make sure a debuggable build of $packageName is installed, or use -PushOnly for release builds."
}

& $adbPath @adbArgs shell rm -f /data/local/tmp/filmnotes.db | Out-Null

if (Test-Path -LiteralPath $picturesDir -PathType Container) {
    $jpgs = Get-ChildItem -LiteralPath $picturesDir -Filter *.jpg -File
    if ($jpgs.Count -gt 0) {
        $devicePicturesDir = "/sdcard/Android/data/$packageName/files/Pictures"
        Write-Host "Pushing $($jpgs.Count) complementary pictures to $devicePicturesDir..."
        & $adbPath @adbArgs shell mkdir -p $devicePicturesDir
        if ($LASTEXITCODE -ne 0) { Write-Warning "Could not create $devicePicturesDir; skipping pictures push." }
        else {
            foreach ($jpg in $jpgs) {
                & $adbPath @adbArgs push $jpg.FullName "$devicePicturesDir/$($jpg.Name)"
                if ($LASTEXITCODE -ne 0) { throw "Failed to push $($jpg.Name)." }
            }
        }
    }
}

& $adbPath @adbArgs shell am start -n $mainActivity
if ($LASTEXITCODE -ne 0) { throw "Failed to start $mainActivity." }

Write-Host "Demo database loaded and $packageName launched."
