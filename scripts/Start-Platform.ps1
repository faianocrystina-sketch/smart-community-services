[CmdletBinding()]
param(
    [switch]$DatabaseOnly,
    [int]$TimeoutSeconds = 240
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        throw '未找到 Docker。请先安装并启动 Docker Desktop（Linux containers）。'
    }
    & docker info --format '{{.ServerVersion}}'
    if ($LASTEXITCODE -ne 0) { throw 'Docker Engine 未就绪，请先启动 Docker Desktop。' }
    if (-not (Test-Path -LiteralPath '.env')) {
        Copy-Item -LiteralPath '.env.example' -Destination '.env'
        Write-Host '已创建本地 .env，使用公开的课程演示凭据。'
    }
    if ($DatabaseOnly) {
        & docker compose up -d --wait --wait-timeout $TimeoutSeconds mysql
        if ($LASTEXITCODE -ne 0) { throw 'MySQL 启动失败，请查看 docker compose logs mysql。' }
        Write-Host 'MySQL 已就绪。连接端口在 .env 的 MYSQL_PORT 中配置，默认 3307。'
        return
    }
    & docker compose up -d --build
    if ($LASTEXITCODE -ne 0) { throw '容器构建或启动失败，请查看 docker compose logs。' }
    $webPort = '8088'
    $portSetting = Get-Content -LiteralPath '.env' | Where-Object { $_ -match '^WEB_PORT=([0-9]+)$' } | Select-Object -Last 1
    if ($portSetting) { $webPort = ($portSetting -split '=', 2)[1] }
    $baseUrl = "http://localhost:$webPort"
    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    do {
        try {
            $response = Invoke-RestMethod -Uri "$baseUrl/api/v1/health" -TimeoutSec 5
            if ($response.status -eq 'UP') {
                Write-Host "平台已就绪：$baseUrl"
                Write-Host '演示账号：admin / staff / staff2 / finance / resident / resident2，密码 Community123!'
                return
            }
        } catch { }
        Start-Sleep -Seconds 3
    } while ([DateTime]::UtcNow -lt $deadline)
    throw '后端未在限定时间内就绪。运行 docker compose logs backend mysql frontend 排查。'
} finally {
    Pop-Location
}
