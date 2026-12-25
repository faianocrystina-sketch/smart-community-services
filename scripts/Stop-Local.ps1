[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot

function Stop-PidFile {
    param([string]$PidFile, [string]$Label)
    if (-not (Test-Path -LiteralPath $PidFile)) { return }
    $raw = (Get-Content -LiteralPath $PidFile -ErrorAction SilentlyContinue | Select-Object -First 1)
    if ($raw -and ($raw.Trim() -match '^\d+$')) {
        $procId = [int]$raw.Trim()
        $proc = Get-Process -Id $procId -ErrorAction SilentlyContinue
        if ($proc) {
            Write-Host "正在停止 $Label (PID $procId)..."
            Stop-Process -Id $procId -Force -ErrorAction SilentlyContinue
            $proc.WaitForExit(5000) | Out-Null
        }
    }
    Remove-Item -LiteralPath $PidFile -Force -ErrorAction SilentlyContinue
}

function Import-PortSetting {
    param([string]$EnvPath)
    $port = 3307
    if (Test-Path -LiteralPath $EnvPath) {
        $line = Get-Content -LiteralPath $EnvPath -Encoding UTF8 | Where-Object { $_ -match '^\s*MYSQL_PORT=(\d+)' } | Select-Object -Last 1
        if ($line -and ($line -match '^\s*MYSQL_PORT=(\d+)')) { $port = [int]$matches[1] }
    }
    return $port
}

try {
    $runDir = Join-Path $projectRoot '.tools\local-run'
    Stop-PidFile -PidFile (Join-Path $runDir 'frontend.pid') -Label 'Vite 前端'
    Stop-PidFile -PidFile (Join-Path $runDir 'backend.pid') -Label 'Spring Boot 后端'

    $mysqlPidFile = Join-Path $runDir 'mysql.pid'
    $mysqlPort = Import-PortSetting -EnvPath (Join-Path $projectRoot '.env')
    if (Test-Path -LiteralPath $mysqlPidFile) {
        $rawPid = (Get-Content -LiteralPath $mysqlPidFile -ErrorAction SilentlyContinue | Select-Object -First 1)
        $mysqladmin = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqladmin.exe'
        if (-not (Test-Path -LiteralPath $mysqladmin)) {
            $cmd = Get-Command mysqladmin -ErrorAction SilentlyContinue
            if ($cmd) { $mysqladmin = $cmd.Source } else { $mysqladmin = $null }
        }
        if ($rawPid -and ($rawPid.Trim() -match '^\d+$')) {
            $mpid = [int]$rawPid.Trim()
            $mproc = Get-Process -Id $mpid -ErrorAction SilentlyContinue
            if ($mproc) {
                if ($mysqladmin) {
                    Write-Host "正在优雅关闭本机 MySQL (127.0.0.1:$mysqlPort, PID $mpid)..."
                    & $mysqladmin --host=127.0.0.1 --port=$mysqlPort --user=root shutdown 2>$null | Out-Null
                    $mproc.WaitForExit(15000) | Out-Null
                }
                if (-not $mproc.HasExited) {
                    Write-Host "强制停止本机 MySQL (PID $mpid)..."
                    Stop-Process -Id $mpid -Force -ErrorAction SilentlyContinue
                }
            }
        }
        Remove-Item -LiteralPath $mysqlPidFile -Force -ErrorAction SilentlyContinue
    }
    Write-Host '本机非 Docker 服务已停止（未触碰系统全局 MySQL Windows 服务）。'
} finally {
    Pop-Location
}
