[CmdletBinding()]
param(
    [switch]$DatabaseOnly,
    [switch]$BackendOnly,
    [switch]$FrontendOnly,
    [switch]$DevRun,
    [switch]$RebuildBackend,
    [string]$MySqlDataDir = '',
    [int]$TimeoutSeconds = 180
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot

function Import-EnvFile {
    param([string]$Path)
    if (-not (Test-Path -LiteralPath $Path)) { return }
    foreach ($line in Get-Content -LiteralPath $Path -Encoding UTF8) {
        $trimmed = $line.Trim()
        if (-not $trimmed -or $trimmed.StartsWith('#')) { continue }
        $idx = $trimmed.IndexOf('=')
        if ($idx -lt 1) { continue }
        $key = $trimmed.Substring(0, $idx).Trim()
        $val = $trimmed.Substring($idx + 1).Trim()
        if (($val.StartsWith('"') -and $val.EndsWith('"') -and $val.Length -ge 2) -or
            ($val.StartsWith("'") -and $val.EndsWith("'") -and $val.Length -ge 2)) {
            $val = $val.Substring(1, $val.Length - 2)
        }
        [Environment]::SetEnvironmentVariable($key, $val, 'Process')
    }
}

function Get-ListeningPid {
    param([int]$Port)
    $conn = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($conn) { return [int]$conn.OwningProcess }
    return $null
}

function Find-MySqlBinDir {
    $preferred = 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
    if (Test-Path -LiteralPath (Join-Path $preferred 'mysqld.exe')) { return $preferred }
    $cmd = Get-Command mysqld -ErrorAction SilentlyContinue
    if ($cmd) { return Split-Path -Parent $cmd.Source }
    throw '未找到本机 MySQL 8.0（mysqld.exe）。请先安装 MySQL Server 8.0 并加入 PATH 或置于默认目录。'
}

function Resolve-LocalMySqlDataDir {
    param([string]$Explicit, [string]$Root)
    if ($Explicit) { return $Explicit }
    if ($env:LOCAL_MYSQL_DATA_DIR) { return $env:LOCAL_MYSQL_DATA_DIR }
    if ($Root -match '^[\x00-\x7F]+$') {
        return Join-Path $Root '.tools\local-mysql\data'
    }
    if (Test-Path -LiteralPath 'D:\mysql') {
        return 'D:\mysql\smart-community-data'
    }
    return 'C:\Users\Public\Documents\smart-community-mysql\data'
}

function Find-Jdk21Home {
    $toolsJdk = Join-Path $projectRoot '.tools\jdk21'
    if (Test-Path -LiteralPath $toolsJdk) {
        $dir = Get-ChildItem -LiteralPath $toolsJdk -Directory | Where-Object {
            Test-Path -LiteralPath (Join-Path $_.FullName 'bin\java.exe')
        } | Select-Object -First 1
        if ($dir) { return $dir.FullName }
    }
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
        $verOut = & cmd /c "`"$env:JAVA_HOME\bin\java.exe`" -version 2>&1" | Out-String
        if ($verOut -match 'version "(\d+)') {
            if ([int]$matches[1] -ge 21) { return $env:JAVA_HOME }
        }
    }
    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    if ($javaCmd) {
        $verOut = & cmd /c "`"$($javaCmd.Source)`" -version 2>&1" | Out-String
        if ($verOut -match 'version "(\d+)') {
            if ([int]$matches[1] -ge 21) {
                return Split-Path -Parent (Split-Path -Parent $javaCmd.Source)
            }
        }
    }
    throw '未找到 JDK 21+。请放置到 .tools\jdk21 或安装 JDK 21 并设置 JAVA_HOME。'
}

function Start-LocalMySql {
    param([string]$BinDir, [string]$DataDir, [int]$Port, [string]$DbUser, [string]$DbPassword, [string]$RunDir)
    $mysqld = Join-Path $BinDir 'mysqld.exe'
    $mysql = Join-Path $BinDir 'mysql.exe'
    $mysqladmin = Join-Path $BinDir 'mysqladmin.exe'
    $baseDir = Split-Path -Parent $BinDir

    if (-not (Get-ListeningPid -Port $Port)) {
        New-Item -ItemType Directory -Force -Path $DataDir | Out-Null
        if (-not (Test-Path -LiteralPath (Join-Path $DataDir 'mysql'))) {
            Write-Host "正在初始化本机 MySQL 8.0 数据目录：$DataDir ..."
            & $mysqld "--basedir=$baseDir" "--datadir=$DataDir" --initialize-insecure --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci --console 2>&1 | Out-Null
            if ($LASTEXITCODE -ne 0) { throw "MySQL 数据目录初始化失败（退出码 $LASTEXITCODE）。" }
        }
        $outLog = Join-Path $RunDir 'mysql.out.log'
        $errLog = Join-Path $RunDir 'mysql.err.log'
        Write-Host "正在启动本机 MySQL 8.0（127.0.0.1:$Port）..."
        $proc = Start-Process -FilePath $mysqld -ArgumentList @(
            "--basedir=$baseDir",
            "--datadir=$DataDir",
            "--port=$Port",
            '--bind-address=127.0.0.1',
            '--character-set-server=utf8mb4',
            '--collation-server=utf8mb4_0900_ai_ci',
            '--ngram-token-size=2',
            '--default-time-zone=+08:00',
            '--mysqlx=0',
            '--console'
        ) -RedirectStandardOutput $outLog -RedirectStandardError $errLog -WindowStyle Hidden -PassThru
        Set-Content -LiteralPath (Join-Path $RunDir 'mysql.pid') -Value $proc.Id -Encoding Ascii

        $ready = $false
        for ($i = 0; $i -lt 30; $i++) {
            & $mysqladmin --host=127.0.0.1 --port=$Port --user=root ping 2>$null | Out-Null
            if ($LASTEXITCODE -eq 0) { $ready = $true; break }
            if ($proc.HasExited) { throw "本机 MySQL 进程异常退出，请查看 $errLog" }
            Start-Sleep -Seconds 1
        }
        if (-not $ready) { throw "本机 MySQL 在 30 秒内未就绪，请查看 $errLog" }
    } else {
        Write-Host "检测到 127.0.0.1:$Port 已有 MySQL 监听，跳过拉起，仅确认库表与账号..."
    }

    $escPass = $DbPassword.Replace("'", "''")
    $escUser = $DbUser.Replace("'", "''")
    $sql = @"
CREATE DATABASE IF NOT EXISTS community DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '$escUser'@'127.0.0.1' IDENTIFIED WITH mysql_native_password BY '$escPass';
ALTER USER '$escUser'@'127.0.0.1' IDENTIFIED WITH mysql_native_password BY '$escPass';
CREATE USER IF NOT EXISTS '$escUser'@'localhost' IDENTIFIED WITH mysql_native_password BY '$escPass';
ALTER USER '$escUser'@'localhost' IDENTIFIED WITH mysql_native_password BY '$escPass';
GRANT ALL PRIVILEGES ON community.* TO '$escUser'@'127.0.0.1';
GRANT ALL PRIVILEGES ON community.* TO '$escUser'@'localhost';
FLUSH PRIVILEGES;
"@
    $sql | & $mysql --host=127.0.0.1 --port=$Port --user=root --default-character-set=utf8mb4
    if ($LASTEXITCODE -ne 0) { throw '本机 MySQL 初始化 community 数据库与账号失败。' }
    Write-Host "本机 MySQL 8.0 已就绪（127.0.0.1:$Port，数据目录：$DataDir）。"
}

try {
    if (-not (Test-Path -LiteralPath '.env') -and (Test-Path -LiteralPath '.env.example')) {
        Copy-Item -LiteralPath '.env.example' -Destination '.env'
        Write-Host '未检测到 .env，已从 .env.example 创建默认本地配置。'
    }
    Import-EnvFile -Path (Join-Path $projectRoot '.env')

    $runDir = Join-Path $projectRoot '.tools\local-run'
    $uploadDir = Join-Path $projectRoot 'uploads'
    New-Item -ItemType Directory -Force -Path $runDir, $uploadDir | Out-Null

    $mysqlPort = if ($env:MYSQL_PORT -match '^\d+$') { [int]$env:MYSQL_PORT } else { 3307 }
    $backendPort = if ($env:BACKEND_PORT -match '^\d+$') { [int]$env:BACKEND_PORT } else { 8080 }
    $frontendPort = 5173
    $dbUser = if ($env:DB_USERNAME) { $env:DB_USERNAME } else { 'community' }
    $dbPass = if ($env:DB_PASSWORD) { $env:DB_PASSWORD } else { 'community_demo_only' }
    $profile = if ($env:SPRING_PROFILES_ACTIVE) { $env:SPRING_PROFILES_ACTIVE } else { 'demo' }

    $env:DB_USERNAME = $dbUser
    $env:DB_PASSWORD = $dbPass
    $env:SPRING_PROFILES_ACTIVE = $profile
    $env:UPLOAD_DIR = $uploadDir
    $env:SERVER_PORT = "$backendPort"
    $env:DB_URL = "jdbc:mysql://127.0.0.1:$mysqlPort/community?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false"
    if ($env:QDRANT_URL -and $env:QDRANT_URL -match '://qdrant:') {
        $env:QDRANT_URL = 'http://127.0.0.1:6333'
    }

    if (-not $BackendOnly -and -not $FrontendOnly) {
        $mysqlBinDir = Find-MySqlBinDir
        $resolvedDataDir = Resolve-LocalMySqlDataDir -Explicit $MySqlDataDir -Root $projectRoot
        Start-LocalMySql -BinDir $mysqlBinDir -DataDir $resolvedDataDir -Port $mysqlPort -DbUser $dbUser -DbPassword $dbPass -RunDir $runDir
    }
    if ($DatabaseOnly) { return }

    if (-not $FrontendOnly) {
        $jdkHome = Find-Jdk21Home
        $env:JAVA_HOME = $jdkHome
        $env:Path = "$jdkHome\bin;$env:Path"

        if (-not (Get-ListeningPid -Port $backendPort)) {
            $outLog = Join-Path $runDir 'backend.out.log'
            $errLog = Join-Path $runDir 'backend.err.log'
            if ($DevRun) {
                Write-Host "正在以开发源码模式启动后端（127.0.0.1:$backendPort）..."
                $proc = Start-Process -FilePath 'cmd.exe' -ArgumentList '/c', '.\mvnw.cmd spring-boot:run' -WorkingDirectory (Join-Path $projectRoot 'backend') -RedirectStandardOutput $outLog -RedirectStandardError $errLog -WindowStyle Hidden -PassThru
            } else {
                $jar = Get-ChildItem -LiteralPath (Join-Path $projectRoot 'backend\target') -Filter 'community-services-*.jar' -ErrorAction SilentlyContinue |
                    Where-Object { $_.Name -notmatch '\.original$' } |
                    Select-Object -First 1
                if ($RebuildBackend -or -not $jar) {
                    Write-Host '正在编译打包后端 JAR...'
                    Push-Location (Join-Path $projectRoot 'backend')
                    try {
                        & .\mvnw.cmd package -DskipTests
                        if ($LASTEXITCODE -ne 0) { throw '后端打包失败。' }
                    } finally { Pop-Location }
                    $jar = Get-ChildItem -LiteralPath (Join-Path $projectRoot 'backend\target') -Filter 'community-services-*.jar' |
                        Where-Object { $_.Name -notmatch '\.original$' } |
                        Select-Object -First 1
                }
                if (-not $jar) { throw '未找到后端可执行 JAR。' }
                Write-Host "正在启动本机后端服务（127.0.0.1:$backendPort）..."
                $proc = Start-Process -FilePath (Join-Path $jdkHome 'bin\java.exe') -ArgumentList '-jar', $jar.FullName -WorkingDirectory $projectRoot -RedirectStandardOutput $outLog -RedirectStandardError $errLog -WindowStyle Hidden -PassThru
            }
            Set-Content -LiteralPath (Join-Path $runDir 'backend.pid') -Value $proc.Id -Encoding Ascii

            $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
            $healthy = $false
            do {
                try {
                    $resp = Invoke-RestMethod -Uri "http://127.0.0.1:$backendPort/api/v1/health" -TimeoutSec 3
                    if ($resp.status -eq 'UP') { $healthy = $true; break }
                } catch { }
                if ($proc.HasExited) { throw "后端进程异常退出，请查看 $outLog 与 $errLog" }
                Start-Sleep -Seconds 2
            } while ([DateTime]::UtcNow -lt $deadline)
            if (-not $healthy) { throw "后端在 $TimeoutSeconds 秒内未就绪，请查看 $outLog 与 $errLog" }
        } else {
            Write-Host "检测到 127.0.0.1:$backendPort 已有后端监听。"
        }
        Write-Host "本机后端已就绪：http://localhost:$backendPort/api/v1/health"
    }
    if ($BackendOnly) { return }

    $frontendDir = Join-Path $projectRoot 'frontend'
    if (-not (Test-Path -LiteralPath (Join-Path $frontendDir 'node_modules'))) {
        Write-Host '首次本机运行正在安装前端依赖（npm ci）...'
        & npm --prefix $frontendDir ci
        if ($LASTEXITCODE -ne 0) { throw '前端依赖安装失败。' }
    }
    if (-not (Get-ListeningPid -Port $frontendPort)) {
        $nodeExe = (Get-Command node -ErrorAction Stop).Source
        $viteJs = Join-Path $frontendDir 'node_modules\vite\bin\vite.js'
        if (-not (Test-Path -LiteralPath $viteJs)) { throw '未找到 frontend\node_modules\vite\bin\vite.js，请先在 frontend 目录执行 npm ci。' }
        $env:API_TARGET = "http://127.0.0.1:$backendPort"
        $outLog = Join-Path $runDir 'frontend.out.log'
        $errLog = Join-Path $runDir 'frontend.err.log'
        Write-Host "正在启动本机 Vite 前端（http://localhost:$frontendPort）..."
        $proc = Start-Process -FilePath $nodeExe -ArgumentList $viteJs, '--host', '127.0.0.1', '--port', "$frontendPort", '--strictPort' -WorkingDirectory $frontendDir -RedirectStandardOutput $outLog -RedirectStandardError $errLog -WindowStyle Hidden -PassThru
        Set-Content -LiteralPath (Join-Path $runDir 'frontend.pid') -Value $proc.Id -Encoding Ascii

        $deadline = [DateTime]::UtcNow.AddSeconds(60)
        $webOk = $false
        do {
            try {
                $r = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:$frontendPort/" -TimeoutSec 2
                if ($r.StatusCode -eq 200) { $webOk = $true; break }
            } catch { }
            if ($proc.HasExited) { throw "前端进程异常退出，请查看 $outLog 与 $errLog" }
            Start-Sleep -Milliseconds 700
        } while ([DateTime]::UtcNow -lt $deadline)
        if (-not $webOk) { throw "前端在 60 秒内未就绪，请查看 $outLog 与 $errLog" }
    } else {
        Write-Host "检测到 127.0.0.1:$frontendPort 已有前端监听。"
    }

    Write-Host ''
    Write-Host "本机平台已就绪（非 Docker 模式）：http://localhost:$frontendPort"
    Write-Host "后端接口地址：http://localhost:$backendPort/api/v1/health"
    Write-Host "本地 MySQL 端口：127.0.0.1:$mysqlPort"
    Write-Host '演示账号：admin / staff / staff2 / finance / resident / resident2（统一密码 Community123!）'
    Write-Host '停止全部本机服务：powershell -ExecutionPolicy Bypass -File scripts/Stop-Local.ps1'
} finally {
    Pop-Location
}
