[CmdletBinding()]
param(
    [string]$ReportsDirectory = 'backend/target/surefire-reports',
    [string]$OutputFile = 'docs/evidence/backend-v2.0.json',
    [string]$Stage = 'v2.0.0',
    [string]$BuildLog = ''
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$reportsPath = if ([IO.Path]::IsPathRooted($ReportsDirectory)) { $ReportsDirectory } else { Join-Path $projectRoot $ReportsDirectory }
$outputPath = if ([IO.Path]::IsPathRooted($OutputFile)) { $OutputFile } else { Join-Path $projectRoot $OutputFile }
$reports = @(Get-ChildItem -LiteralPath $reportsPath -Filter 'TEST-*.xml' -File | Sort-Object Name)
if ($reports.Count -eq 0) { throw "No Surefire XML reports found in $reportsPath" }

$suites = @()
$environments = @()
foreach ($report in $reports) {
    $settings = New-Object System.Xml.XmlReaderSettings
    $settings.DtdProcessing = [System.Xml.DtdProcessing]::Prohibit
    $settings.XmlResolver = $null
    $reader = [System.Xml.XmlReader]::Create($report.FullName, $settings)
    try {
        $document = New-Object System.Xml.XmlDocument
        $document.XmlResolver = $null
        $document.Load($reader)
    } finally { $reader.Dispose() }
    $suite = $document.DocumentElement
    if ($suite.LocalName -ne 'testsuite') { throw "Unexpected Surefire XML root in $($report.Name)" }
    $count = [int]$suite.GetAttribute('tests')
    $failures = [int]$suite.GetAttribute('failures')
    $errors = [int]$suite.GetAttribute('errors')
    $skipped = [int]$suite.GetAttribute('skipped')
    $cases = @($suite.SelectNodes('testcase') | ForEach-Object {
        $caseStatus = if ($_.SelectSingleNode('failure')) { 'FAILED' } elseif ($_.SelectSingleNode('error')) { 'ERROR' } elseif ($_.SelectSingleNode('skipped')) { 'SKIPPED' } else { 'PASSED' }
        [ordered]@{ name = $_.GetAttribute('name'); status = $caseStatus }
    })
    $properties = @{}
    foreach ($property in $suite.SelectNodes('properties/property')) {
        if ($property.GetAttribute('name') -in @('java.version', 'os.name', 'os.arch', 'os.version')) {
            $properties[$property.GetAttribute('name')] = $property.GetAttribute('value')
        }
    }
    $environments += [pscustomobject]$properties
    $suites += [ordered]@{
        name = $suite.GetAttribute('name')
        tests = $count
        passed = $count - $failures - $errors - $skipped
        failures = $failures
        errors = $errors
        skipped = $skipped
        durationSeconds = [double]::Parse($suite.GetAttribute('time'), [Globalization.CultureInfo]::InvariantCulture)
        reportFile = $report.Name
        reportModifiedAtUtc = $report.LastWriteTimeUtc.ToString('o')
        reportSha256 = (Get-FileHash -LiteralPath $report.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
        cases = $cases
    }
}

$total = 0; $passed = 0; $failures = 0; $errors = 0; $skipped = 0; $duration = 0.0
foreach ($suite in $suites) {
    $total += $suite.tests
    $passed += $suite.passed
    $failures += $suite.failures
    $errors += $suite.errors
    $skipped += $suite.skipped
    $duration += $suite.durationSeconds
}
$revision = $null
$dirty = $null
if (Get-Command git -ErrorAction SilentlyContinue) {
    $revision = (& git -C $projectRoot rev-parse HEAD 2>$null | Out-String).Trim()
    $dirty = [bool](& git -C $projectRoot status --porcelain 2>$null)
}
$environment = @($environments | ForEach-Object { $_ | ConvertTo-Json -Compress } | Select-Object -Unique | ForEach-Object { $_ | ConvertFrom-Json })
$evidence = [ordered]@{
    schemaVersion = 1
    stage = $Stage
    collectedAt = [DateTimeOffset]::Now.ToString('o')
    source = 'Latest retained Surefire TEST-*.xml files; reports may originate from different invocations.'
    collector = 'scripts/Collect-TestEvidence.ps1'
    gitRevisionAtCollection = $revision
    workingTreeHasChanges = $dirty
    summary = [ordered]@{
        suites = $suites.Count
        tests = $total
        passed = $passed
        failures = $failures
        errors = $errors
        skipped = $skipped
        summedSuiteDurationSeconds = [Math]::Round($duration, 3)
        status = if ($failures -eq 0 -and $errors -eq 0) { 'ALL_RECORDED_TESTS_PASSED' } else { 'RECORDED_FAILURES' }
    }
    environments = $environment
    suites = $suites
    limitations = @(
        'Collects existing XML only; it does not run tests or prove a new Maven verify succeeded.',
        'Summed suite duration is not full-build wall time or a performance benchmark.',
        'Provider stubs and injected embeddings do not establish real model capability or accuracy.',
        'No passwords, API keys, full JVM properties, prompts or request logs are exported.'
    )
}
if ($BuildLog) {
    $buildLogPath = if ([IO.Path]::IsPathRooted($BuildLog)) { $BuildLog } else { Join-Path $projectRoot $BuildLog }
    $buildText = [IO.File]::ReadAllText($buildLogPath)
    $summaries = [regex]::Matches($buildText, 'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)')
    $lastSummary = if ($summaries.Count) { $summaries[$summaries.Count - 1] } else { $null }
    $summaryMatches = $lastSummary -and [int]$lastSummary.Groups[1].Value -eq $total -and [int]$lastSummary.Groups[2].Value -eq $failures -and [int]$lastSummary.Groups[3].Value -eq $errors -and [int]$lastSummary.Groups[4].Value -eq $skipped
    $evidence.build = [ordered]@{
        logFile = [IO.Path]::GetFileName($buildLogPath)
        buildSuccess = [bool]($buildText -match 'BUILD SUCCESS')
        summaryMatchesCollectedReports = [bool]$summaryMatches
        testSummary = if ($lastSummary) { $lastSummary.Value } else { $null }
        logSha256 = (Get-FileHash -LiteralPath $buildLogPath -Algorithm SHA256).Hash.ToLowerInvariant()
    }
}
[IO.Directory]::CreateDirectory((Split-Path -Parent $outputPath)) | Out-Null
[IO.File]::WriteAllText($outputPath, ($evidence | ConvertTo-Json -Depth 10) + [Environment]::NewLine, (New-Object Text.UTF8Encoding($false)))
Write-Output "Collected $total tests in $($suites.Count) suites: $passed passed, $failures failures, $errors errors, $skipped skipped."
Write-Output "Evidence: $outputPath"
