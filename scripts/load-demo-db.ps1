param(
    [switch]$SkipBuild,
    [switch]$PushOnly,
    [string]$Serial
)

$ErrorActionPreference = "Stop"

$packageName = "com.tommihirvonen.exifnotes"
$mainActivity = "$packageName/.MainActivity"
$repoRoot = Split-Path -Parent $PSScriptRoot
$dbPath = Join-Path $repoRoot "data\build\demo\exifnotes-demo.db"

if (-not $SkipBuild) {
    Write-Host "Generating demo database..."
    Push-Location $repoRoot
    try {
        .\gradlew.bat :data:generateDemoDatabase
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle task :data:generateDemoDatabase failed with exit code $LASTEXITCODE"
        }
    } finally {
        Pop-Location
    }
}

if (-not (Test-Path $dbPath)) {
    throw "Demo database not found at '$dbPath'. Run without -SkipBuild to generate it."
}

function Resolve-AdbPath {
    param([string]$RepoRoot)

    $fromPath = Get-Command adb -ErrorAction SilentlyContinue
    if ($fromPath) {
        return $fromPath.Source
    }

    $sdkCandidates = New-Object System.Collections.Generic.List[string]
    if ($env:ANDROID_HOME) { $sdkCandidates.Add($env:ANDROID_HOME) }
    if ($env:ANDROID_SDK_ROOT) { $sdkCandidates.Add($env:ANDROID_SDK_ROOT) }

    $localPropsPath = Join-Path $RepoRoot "local.properties"
    if (Test-Path $localPropsPath) {
        $sdkLine = Get-Content $localPropsPath | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
        if ($sdkLine) {
            $rawDir = $sdkLine -replace '^sdk\.dir=', ''
            $unescaped = $rawDir -replace '\\:', ':' -replace '\\\\', '\'
            $sdkCandidates.Add($unescaped.Trim())
        }
    }

    if ($env:LOCALAPPDATA) {
        $sdkCandidates.Add((Join-Path $env:LOCALAPPDATA "Android\Sdk"))
    }

    foreach ($sdk in ($sdkCandidates | Select-Object -Unique)) {
        $candidate = Join-Path $sdk "platform-tools\adb.exe"
        if (Test-Path $candidate) {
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

$devicesOutput = & $adbPath @adbArgs devices
$connected = $devicesOutput | Select-String -Pattern "\tdevice$"
if (-not $connected) {
    throw "No connected Android emulator or device found. Start an emulator or pass -Serial <id>."
}

if ($PushOnly) {
    $targetPath = "/sdcard/Download/exifnotes-demo.db"
    Write-Host "Pushing demo database to $targetPath..."
    & $adbPath @adbArgs push $dbPath $targetPath
    if ($LASTEXITCODE -ne 0) { throw "adb push failed." }
    Write-Host ""
    Write-Host "Done! Open Exif Notes -> Settings -> Import database and select exifnotes-demo.db from Downloads."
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
& $adbPath @adbArgs shell am start -n $mainActivity
if ($LASTEXITCODE -ne 0) { throw "Failed to start $mainActivity." }

Write-Host "Demo database loaded and $packageName launched."
