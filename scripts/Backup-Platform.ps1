[CmdletBinding()]
param([string]$OutputDirectory)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $projectRoot 'backups' }
$backupRoot = Join-Path ([IO.Path]::GetFullPath($OutputDirectory)) (Get-Date -Format 'yyyyMMdd-HHmmss-fff')
$pausedServices = @()
Push-Location $projectRoot
try {
    & docker compose ps mysql
    if ($LASTEXITCODE -ne 0) { throw '无法访问项目 MySQL 服务。' }
    New-Item -ItemType Directory -Path $backupRoot -ErrorAction Stop | Out-Null
    $runningServices = @(& docker compose ps --status running --services)
    if ($LASTEXITCODE -ne 0) { throw '无法读取容器状态。' }
    $pausedServices = @('frontend', 'backend' | Where-Object { $_ -in $runningServices })
    if ($pausedServices.Count -gt 0) {
        Write-Host '暂时停止应用写入，以同时备份数据库和附件。'
        & docker compose stop @pausedServices
        if ($LASTEXITCODE -ne 0) { throw '无法停止应用，备份已中止。' }
    }
    & docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysqldump --user="$MYSQL_USER" --single-transaction --no-tablespaces --set-gtid-purged=OFF --default-character-set=utf8mb4 --result-file=/tmp/community-backup.sql "$MYSQL_DATABASE"'
    if ($LASTEXITCODE -ne 0) { throw '数据库导出失败。' }
    & docker compose cp 'mysql:/tmp/community-backup.sql' (Join-Path $backupRoot 'database.sql')
    if ($LASTEXITCODE -ne 0) { throw '无法复制数据库备份。' }
    $backendContainer = @(& docker compose ps -a -q backend)
    if ($backendContainer.Count -gt 0) {
        & docker compose cp 'backend:/app/uploads' (Join-Path $backupRoot 'uploads')
        if ($LASTEXITCODE -ne 0) { throw '附件备份失败，该备份目录不可用于完整恢复。' }
    } else {
        throw '后端容器不存在，无法确认附件卷内容。请先运行 docker compose create backend 后重新备份；不将空目录当作完整附件备份。'
    }
    $revision = & git rev-parse HEAD 2>$null
    [ordered]@{
        createdAt = [DateTimeOffset]::Now.ToString('o')
        project = 'smart-community-services'
        gitRevision = "$revision"
        database = 'community'
        databaseFile = 'database.sql'
        uploadsDirectory = 'uploads'
        applicationWritesPaused = $true
    } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $backupRoot 'manifest.json') -Encoding UTF8
    Write-Host "备份完成：$backupRoot"
} finally {
    if ($pausedServices.Count -gt 0) {
        & docker compose start @pausedServices
        if ($LASTEXITCODE -ne 0) { Write-Warning '应用恢复启动失败，请运行 docker compose up -d。' }
    }
    Pop-Location
}
