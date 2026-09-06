[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$BackupDirectory,
    [ValidatePattern('^[a-z][a-z0-9-]+$')][string]$TargetProject = 'smart-community-restore',
    [ValidateRange(1024, 65535)][int]$MysqlPort = 13307,
    [ValidateRange(1024, 65535)][int]$BackendPort = 18080,
    [ValidateRange(1024, 65535)][int]$WebPort = 18088
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$backupRoot = (Resolve-Path -LiteralPath $BackupDirectory).Path
if ($TargetProject -eq 'smart-community-services') { throw '恢复脚本只允许写入独立项目，不能覆盖当前平台。' }
foreach ($required in @('database.sql', 'uploads', 'manifest.json')) {
    if (-not (Test-Path -LiteralPath (Join-Path $backupRoot $required))) { throw "备份缺少 $required。" }
}
$oldMysqlPort = $env:MYSQL_PORT
$oldBackendPort = $env:BACKEND_PORT
$oldWebPort = $env:WEB_PORT
$env:MYSQL_PORT = "$MysqlPort"
$env:BACKEND_PORT = "$BackendPort"
$env:WEB_PORT = "$WebPort"
Push-Location $projectRoot
try {
    $existing = @(& docker compose -p $TargetProject ps -a -q)
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose 不可用。' }
    if ($existing.Count -gt 0) { throw '目标项目已有容器，请选择全新的 TargetProject，避免覆盖现有数据。' }
    $existingVolumes = @(& docker volume ls --filter "label=com.docker.compose.project=$TargetProject" --format '{{.Name}}')
    if ($LASTEXITCODE -ne 0) { throw '无法检查目标数据卷。' }
    if ($existingVolumes.Count -gt 0) { throw '目标项目已有持久化卷，请选择全新的 TargetProject。' }
    & docker compose -p $TargetProject up -d --wait --wait-timeout 180 mysql
    if ($LASTEXITCODE -ne 0) { throw '恢复数据库启动失败。' }
    & docker compose -p $TargetProject cp (Join-Path $backupRoot 'database.sql') 'mysql:/tmp/community-restore.sql'
    if ($LASTEXITCODE -ne 0) { throw '复制 SQL 失败。' }
    & docker compose -p $TargetProject exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --user="$MYSQL_USER" --default-character-set=utf8mb4 "$MYSQL_DATABASE" < /tmp/community-restore.sql'
    if ($LASTEXITCODE -ne 0) { throw '数据库恢复失败，请保留现场排查。' }
    & docker compose -p $TargetProject build backend frontend
    if ($LASTEXITCODE -ne 0) { throw '应用镜像构建失败。' }
    & docker compose -p $TargetProject create --no-deps backend
    if ($LASTEXITCODE -ne 0) { throw '恢复应用容器创建失败。' }
    & docker compose -p $TargetProject cp (Join-Path $backupRoot 'uploads/.') 'backend:/app/uploads/'
    if ($LASTEXITCODE -ne 0) { throw '附件恢复失败。' }
    & docker compose -p $TargetProject run --rm --no-deps --user 0 --entrypoint chown backend -R 10001:10001 /app/uploads
    if ($LASTEXITCODE -ne 0) { throw '无法设置恢复附件的应用访问权限。' }
    & docker compose -p $TargetProject up -d
    if ($LASTEXITCODE -ne 0) { throw '恢复应用启动失败。' }
    Write-Host "已在独立项目 $TargetProject 恢复，请打开 http://localhost:$WebPort 验证。"
    Write-Host '后续维护该恢复项目时，请使用同一项目名称和端口环境变量。'
} finally {
    $env:MYSQL_PORT = $oldMysqlPort
    $env:BACKEND_PORT = $oldBackendPort
    $env:WEB_PORT = $oldWebPort
    Pop-Location
}
