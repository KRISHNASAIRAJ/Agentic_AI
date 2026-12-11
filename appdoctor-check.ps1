<#
.SYNOPSIS
    AppDoctor-equivalent readiness gate for Jupiter Connect.

.DESCRIPTION
    Mirrors the checks at https://appdoctor.pages.dev/ for this Android repo:
      1. No secret-bearing files tracked by git
         (keystore.properties, local.properties, .env, *.jks, signing/).
      2. No hardcoded credential-shaped literals in source
         (private keys, sk-/ghp_/AKIA tokens, Supabase publishable/secret
         keys, JWTs, api_key/password/secret/token assignments).
         Findings report file:line only - matched values are never printed.
      3. Testing readiness: JUnit tests exist, none skipped (@Ignore/@Disabled).
      4. Build gate: :app:testDebugUnitTest + :app:lintDebug + :app:assembleDebug
         (with -PminifyDebug=true, so the APK under test is the R8-shrunk one
         CI ships).

    Run before EVERY commit and APK build. CI (.github/workflows/android.yml)
    enforces the same test/lint/build steps on pull requests.
    See docs/APPDOCTOR.md for the full checklist and rationale.

.PARAMETER SkipBuild
    Run only the static checks (1-3); skip the Gradle gate.

.EXAMPLE
    .\appdoctor-check.ps1
    .\appdoctor-check.ps1 -SkipBuild
#>
param([switch]$SkipBuild)

$ErrorActionPreference = 'Continue'
$failures = 0

function Report([string]$Name, [bool]$Ok, [string]$Detail = '') {
    if ($Ok) {
        Write-Host "[PASS] $Name $Detail" -ForegroundColor Green
    } else {
        Write-Host "[FAIL] $Name $Detail" -ForegroundColor Red
        $script:failures++
    }
}

Write-Host '== AppDoctor gate: Jupiter Connect ==' -ForegroundColor Cyan

# --- 1. No tracked secret files -------------------------------------------------
$tracked = git ls-files 2>$null
$secretFiles = @($tracked | Where-Object {
    ($_ -match '(^|/)keystore\.properties$' -or
     $_ -match '(^|/)local\.properties$' -or
     $_ -match '(^|/)\.env$' -or
     $_ -match '\.jks$' -or
     $_ -match '(^|/)signing/')
})
Report 'No tracked secret files' ($secretFiles.Count -eq 0) `
    $(if ($secretFiles.Count) { "-> $($secretFiles -join ', ')" } else { '' })

# --- 2. No hardcoded credential-shaped literals ---------------------------------
$patterns = @(
    '-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----',
    'sk-[A-Za-z0-9_-]{16,}',
    'ghp_[A-Za-z0-9]{20,}',
    'AKIA[A-Z0-9]{16}',
    'sb_publishable_[A-Za-z0-9_-]{8,}',
    'sb_secret_[A-Za-z0-9_-]{8,}',
    'eyJ[A-Za-z0-9_-]{40,}',
    '(api[_-]?key|password|passwd|secret|token)\s*[:=]\s*["''][A-Za-z0-9_-]{16,}["'']'
)
$scanRoots = @('app\src', 'supabase', 'simulator', '.github') |
    Where-Object { Test-Path $_ }
$scanFiles = foreach ($root in $scanRoots) {
    Get-ChildItem -Path $root -Recurse -File -Include *.kt, *.kts, *.ts, *.js, *.py, *.toml, *.yml, *.yaml, *.properties -ErrorAction SilentlyContinue
}
$scanFiles += Get-ChildItem -File -Include *.kts, *.properties -ErrorAction SilentlyContinue
$hits = @()
foreach ($file in $scanFiles) {
    if ($file.FullName -match '\\build\\') { continue }
    foreach ($pattern in $patterns) {
        $m = Select-String -Path $file.FullName -Pattern $pattern -AllMatches -ErrorAction SilentlyContinue
        foreach ($hit in $m) {
            # File:line only - never print the matched credential value.
            $hits += "$($hit.Path):$($hit.LineNumber)"
        }
    }
}
Report 'No hardcoded credentials in source' ($hits.Count -eq 0) `
    $(if ($hits.Count) { "-> $($hits -join '; ')" } else { '' })

# --- 3. Testing readiness ---------------------------------------------------------
$testFiles = @(Get-ChildItem -Path 'app\src\test' -Recurse -Filter '*Test.kt' -ErrorAction SilentlyContinue)
Report 'JUnit tests exist' ($testFiles.Count -gt 0) "($($testFiles.Count) test files)"

$skipped = @(Select-String -Path 'app\src\test\**\*.kt' -Pattern '@Ignore|@Disabled' -ErrorAction SilentlyContinue)
Report 'No skipped tests' ($skipped.Count -eq 0) `
    $(if ($skipped.Count) { "-> $($skipped | ForEach-Object { "$($_.Path):$($_.LineNumber)" })" } else { '' })

# --- 4. Build gate ------------------------------------------------------------------
if (-not $SkipBuild) {
    if (-not $env:ANDROID_HOME -and (Test-Path "$env:LOCALAPPDATA\Android\Sdk")) {
        $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
    }
    Write-Host 'Running Gradle gate: testDebugUnitTest + lintDebug + assembleDebug (R8-shrunk) ...'
    & .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug "-PminifyDebug=true" --no-daemon 2>&1 |
        Select-Object -Last 15
    Report 'Gradle gate (tests + lint + build)' ($LASTEXITCODE -eq 0)
} else {
    Write-Host '[SKIP] Gradle gate (-SkipBuild)' -ForegroundColor Yellow
}

Write-Host ''
if ($failures -gt 0) {
    Write-Host "AppDoctor gate FAILED with $failures problem(s). Fix before committing." -ForegroundColor Red
    exit 1
}
Write-Host 'AppDoctor gate PASSED.' -ForegroundColor Green
exit 0
