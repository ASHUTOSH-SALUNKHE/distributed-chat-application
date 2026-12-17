<#
.SYNOPSIS
    One-command startup for the entire Chat Application (Docker infrastructure, observability stack, and all 5 Spring Boot microservices).
.DESCRIPTION
    1. Loads variables from .env (if present in the workspace root) into the process environment.
    2. Verifies Docker Desktop / daemon is running and automatically executes 'docker compose up -d'
       (or 'docker compose down -v' first when -ResetDb is supplied).
    3. Waits for postgres, redis, cassandra, and kafka containers to report healthy.
    4. Starts EUREKA-SERVICE (8761) and waits for /actuator/health.
    5. Launches API-GATEWAY-SERVICE (7070), AUTH-SERVICE (8082), CORE-SERVICE (8083), and
       NOTIFICATION-SERVICE (8084) in parallel, then waits until all /actuator/health endpoints are UP.
.PARAMETER Background
    Run all 5 microservices headless in the background (logs written to ./logs/<service>.log) instead of opening 5 PowerShell windows.
.PARAMETER ResetDb
    Run 'docker compose down -v' before 'docker compose up -d' for a completely fresh database/Kafka/Redis state.
.PARAMETER Restart
    Stop any already-running microservice processes on ports 8761, 7070, 8082, 8083, 8084 before starting.
.PARAMETER SkipDocker
    Skip running 'docker compose up -d' (still checks that required containers are healthy).
.EXAMPLE
    .\start-services.ps1
.EXAMPLE
    .\start-services.ps1 -Background
.EXAMPLE
    .\start-services.ps1 -ResetDb -Restart
#>

[CmdletBinding()]
param(
    [switch]$Background,
    [switch]$ResetDb,
    [switch]$Restart,
    [switch]$SkipDocker,
    [int]$InfraTimeoutSeconds = 180,
    [int]$ServiceTimeoutSeconds = 150
)

$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$LogsDir = Join-Path $RootDir "logs"
$PidFile = Join-Path $RootDir ".service-pids.json"

Write-Host "=================================================================" -ForegroundColor Cyan
Write-Host "  Chat Application - One-Command Full Stack Startup" -ForegroundColor Cyan
Write-Host "=================================================================" -ForegroundColor Cyan

# 1. Load .env if present
$EnvFile = Join-Path $RootDir ".env"
if (Test-Path $EnvFile) {
    Write-Host "[ENV] Loading variables from .env..." -ForegroundColor Gray
    Get-Content $EnvFile | ForEach-Object {
        $line = $_.Trim()
        if ($line -and -not $line.StartsWith("#")) {
            $parts = $line.Split("=", 2)
            if ($parts.Count -eq 2) {
                $key = $parts[0].Trim()
                $val = $parts[1].Trim()
                [Environment]::SetEnvironmentVariable($key, $val, "Process")
            }
        }
    }
} else {
    Write-Host "[ENV] No .env file found; using application.yml local dev defaults." -ForegroundColor Yellow
}

# 2. Verify Docker daemon is reachable
try {
    docker info --format "{{.ServerVersion}}" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "Docker exited with code $LASTEXITCODE" }
} catch {
    Write-Error "Docker daemon is not running. Start Docker Desktop first, then re-run .\start-services.ps1."
    exit 1
}

# 3. Start Docker Compose infrastructure & observability automatically
Push-Location $RootDir
try {
    if ($ResetDb) {
        Write-Host "[DOCKER] Resetting volumes (docker compose down -v)..." -ForegroundColor Yellow
        docker compose down -v
        if ($LASTEXITCODE -ne 0) { throw "docker compose down -v failed" }
    }

    if (-not $SkipDocker) {
        Write-Host "[DOCKER] Starting infrastructure & observability containers (docker compose up -d)..." -ForegroundColor Cyan
        docker compose up -d
        if ($LASTEXITCODE -ne 0) { throw "docker compose up -d failed" }
    }
} finally {
    Pop-Location
}

# 4. Wait for critical infrastructure containers to be healthy
$RequiredContainers = @("chat-postgres", "chat-redis", "chat-cassandra", "chat-kafka")
$Deadline = (Get-Date).AddSeconds($InfraTimeoutSeconds)

foreach ($container in $RequiredContainers) {
    Write-Host "[DOCKER] Waiting for '$container'..." -NoNewline
    while ($true) {
        $status = docker inspect --format "{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}" $container 2>$null
        if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($status)) {
            Write-Host " NOT FOUND" -ForegroundColor Red
            Write-Error "Container '$container' is not running. Check 'docker compose ps'."
            exit 1
        }
        $status = $status.Trim()
        if ($status -eq "healthy") {
            Write-Host " HEALTHY" -ForegroundColor Green
            break
        }
        if ((Get-Date) -gt $Deadline) {
            Write-Host " TIMEOUT ($status)" -ForegroundColor Red
            Write-Error "Timed out waiting for '$container' to become healthy. Check 'docker logs $container'."
            exit 1
        }
        Write-Host "." -NoNewline
        Start-Sleep -Seconds 3
    }
}

function Test-PortListening {
    param([int]$Port)
    $conn = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
    return ($null -ne $conn)
}

function Stop-ServiceOnPort {
    param([int]$Port, [string]$ServiceName)
    $pids = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue |
        Select-Object -ExpandProperty OwningProcess -Unique
    foreach ($procId in $pids) {
        if ($procId -and $procId -gt 0) {
            Write-Host "[STOP] Stopping existing $ServiceName on port $Port (PID $procId)..." -ForegroundColor Yellow
            Stop-Process -Id $procId -Force -ErrorAction SilentlyContinue
        }
    }
    Start-Sleep -Milliseconds 500
}

function Start-Microservice {
    param(
        [string]$ServiceFolder,
        [int]$Port,
        [string]$Title
    )

    if ($Restart -and (Test-PortListening -Port $Port)) {
        Stop-ServiceOnPort -Port $Port -ServiceName $ServiceFolder
    }

    if (Test-PortListening -Port $Port) {
        Write-Host "[SKIP] $ServiceFolder already listening on port $Port." -ForegroundColor Yellow
        return $null
    }

    $servicePath = Join-Path $RootDir $ServiceFolder
    if (-not (Test-Path $servicePath)) {
        Write-Error "Directory not found: $servicePath"
        exit 1
    }

    if ($Background) {
        if (-not (Test-Path $LogsDir)) {
            New-Item -ItemType Directory -Path $LogsDir -Force | Out-Null
        }
        $outLog = Join-Path $LogsDir "$ServiceFolder.log"
        $errLog = Join-Path $LogsDir "$ServiceFolder.err.log"
        Write-Host "[START] Launching $ServiceFolder (port $Port) in background -> logs/$ServiceFolder.log" -ForegroundColor Cyan
        $proc = Start-Process -FilePath "cmd.exe" `
            -ArgumentList "/c", "mvnw.cmd spring-boot:run" `
            -WorkingDirectory $servicePath `
            -WindowStyle Hidden `
            -RedirectStandardOutput $outLog `
            -RedirectStandardError $errLog `
            -PassThru
        return @{ Service = $ServiceFolder; Port = $Port; Pid = $proc.Id }
    } else {
        Write-Host "[START] Launching $ServiceFolder (port $Port)..." -ForegroundColor Cyan
        $cmd = "`$Host.UI.RawUI.WindowTitle = '$Title'; Set-Location '$servicePath'; .\mvnw.cmd spring-boot:run"
        $proc = Start-Process powershell -ArgumentList "-NoExit", "-Command", $cmd -WorkingDirectory $servicePath -PassThru
        return @{ Service = $ServiceFolder; Port = $Port; Pid = $proc.Id }
    }
}

function Test-HealthEndpoint {
    param([int]$Port)
    try {
        $resp = Invoke-WebRequest -Uri "http://localhost:$Port/actuator/health" -UseBasicParsing -TimeoutSec 2 -ErrorAction Stop
        return ($resp.StatusCode -eq 200)
    } catch {
        return $false
    }
}

$StartedProcs = @()

# 5. Start EUREKA-SERVICE first and wait until it is UP
$eurekaProc = Start-Microservice -ServiceFolder "EUREKA-SERVICE" -Port 8761 -Title "EUREKA-SERVICE (8761)"
if ($eurekaProc) { $StartedProcs += $eurekaProc }

Write-Host "[WAIT] Waiting for EUREKA-SERVICE (http://localhost:8761/actuator/health)..." -NoNewline
$eurekaDeadline = (Get-Date).AddSeconds($ServiceTimeoutSeconds)
while (-not (Test-HealthEndpoint -Port 8761)) {
    if ((Get-Date) -gt $eurekaDeadline) {
        Write-Host " TIMEOUT" -ForegroundColor Red
        Write-Error "EUREKA-SERVICE did not report healthy within ${ServiceTimeoutSeconds}s."
        exit 1
    }
    Write-Host "." -NoNewline
    Start-Sleep -Seconds 3
}
Write-Host " UP" -ForegroundColor Green

# 6. Launch all 4 downstream services immediately in parallel
$DownstreamServices = @(
    @{ Folder = "API-GATEWAY-SERVICE";  Port = 7070; Title = "API-GATEWAY-SERVICE (7070)" },
    @{ Folder = "AUTH-SERVICE";         Port = 8082; Title = "AUTH-SERVICE (8082)" },
    @{ Folder = "CORE-SERVICE";         Port = 8083; Title = "CORE-SERVICE (8083)" },
    @{ Folder = "NOTIFICATION-SERVICE"; Port = 8084; Title = "NOTIFICATION-SERVICE (8084)" }
)

foreach ($svc in $DownstreamServices) {
    $procInfo = Start-Microservice -ServiceFolder $svc.Folder -Port $svc.Port -Title $svc.Title
    if ($procInfo) { $StartedProcs += $procInfo }
}

if ($StartedProcs.Count -gt 0) {
    $StartedProcs | ConvertTo-Json | Set-Content -Path $PidFile -Encoding UTF8
}

# 7. Poll all 4 downstream services concurrently until every one is UP
Write-Host "[WAIT] Waiting for all downstream services to become healthy..." -ForegroundColor Cyan
$Remaining = [System.Collections.Generic.List[hashtable]]::new()
foreach ($svc in $DownstreamServices) { [void]$Remaining.Add($svc) }

$allDeadline = (Get-Date).AddSeconds($ServiceTimeoutSeconds)
while ($Remaining.Count -gt 0) {
    for ($i = $Remaining.Count - 1; $i -ge 0; $i--) {
        $svc = $Remaining[$i]
        if (Test-HealthEndpoint -Port $svc.Port) {
            Write-Host "  [UP] $($svc.Folder) (http://localhost:$($svc.Port)/actuator/health)" -ForegroundColor Green
            $Remaining.RemoveAt($i)
        }
    }
    if ($Remaining.Count -eq 0) { break }
    if ((Get-Date) -gt $allDeadline) {
        foreach ($svc in $Remaining) {
            Write-Warning "$($svc.Folder) on port $($svc.Port) did not report healthy within ${ServiceTimeoutSeconds}s."
        }
        break
    }
    Start-Sleep -Seconds 3
}

# 8. Wait for Eureka registration & Gateway route discovery (prevents cold-start 503s)
Write-Host "[WAIT] Waiting for Eureka service discovery & Gateway routing..." -NoNewline
$eurekaUser = if ($env:EUREKA_USERNAME) { $env:EUREKA_USERNAME } else { "eureka" }
$eurekaPass = if ($env:EUREKA_PASSWORD) { $env:EUREKA_PASSWORD } else { "dev-eureka-secret-2026" }
$authBytes = [System.Text.Encoding]::ASCII.GetBytes("${eurekaUser}:${eurekaPass}")
$eurekaAuth = "Basic " + [Convert]::ToBase64String($authBytes)
$expectedApps = @("AUTH-SERVICE", "CORE-SERVICE", "NOTIFICATION-SERVICE")
$discDeadline = (Get-Date).AddSeconds(60)
$discovered = $false

while ((Get-Date) -lt $discDeadline) {
    try {
        $appsResp = Invoke-RestMethod -Uri "http://localhost:8761/eureka/apps" -Headers @{ Authorization = $eurekaAuth; Accept = "application/json" } -TimeoutSec 3 -ErrorAction Stop
        $registered = @($appsResp.applications.application | Where-Object {
            @($_.instance | Where-Object { $_.status -eq "UP" }).Count -gt 0
        } | ForEach-Object { $_.name })

        $allPresent = $true
        foreach ($app in $expectedApps) {
            if ($registered -notcontains $app) { $allPresent = $false; break }
        }

        if ($allPresent) {
            $gwAuthTest = Invoke-WebRequest -Method Post -Uri "http://localhost:7070/api/auth/captcha/verify" -ContentType "application/json" -Body '{"captchaToken":"1x0000000000000000000000000000000AA"}' -UseBasicParsing -TimeoutSec 3 -ErrorAction Stop
            if ($gwAuthTest.StatusCode -eq 200) {
                $discovered = $true
                break
            }
        }
    } catch {
        # Discovery cache still warming up
    }
    Write-Host "." -NoNewline
    Start-Sleep -Seconds 2
}

if ($discovered) {
    Write-Host " READY" -ForegroundColor Green
} else {
    Write-Host " TIMEOUT" -ForegroundColor Yellow
    Write-Warning "Services are running, but Gateway LoadBalancer cache may need a few more seconds."
}

Write-Host ""
Write-Host "=================================================================" -ForegroundColor Green
Write-Host "  Chat Application Stack Ready!" -ForegroundColor Green
Write-Host "=================================================================" -ForegroundColor Green
Write-Host "  API Gateway : http://localhost:7070"
Write-Host "  Nginx LB    : http://localhost:8088"
Write-Host "  Eureka UI   : http://localhost:8761  (eureka / dev-eureka-secret-2026)"
Write-Host "  Grafana     : http://localhost:3000  (admin / admin)"
Write-Host "  Prometheus  : http://localhost:9090"
Write-Host "  Kafka UI    : http://localhost:8085"
Write-Host "  Mailpit UI  : http://localhost:8025"
Write-Host "  Stop All    : .\stop-services.ps1"
Write-Host "=================================================================" -ForegroundColor Green
