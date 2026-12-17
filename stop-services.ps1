<#
.SYNOPSIS
    Stops all 5 Chat Application Spring Boot microservices in a single command (and optionally Docker containers).
.PARAMETER IncludeDocker
    Also runs 'docker compose down' after stopping the Java microservices.
.EXAMPLE
    .\stop-services.ps1
.EXAMPLE
    .\stop-services.ps1 -IncludeDocker
#>

[CmdletBinding()]
param(
    [switch]$IncludeDocker
)

$ErrorActionPreference = "Continue"
$RootDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$PidFile = Join-Path $RootDir ".service-pids.json"

Write-Host "=================================================================" -ForegroundColor Yellow
Write-Host "  Stopping Chat Application Microservices" -ForegroundColor Yellow
Write-Host "=================================================================" -ForegroundColor Yellow

$Ports = @(8761, 7070, 8082, 8083, 8084)
foreach ($port in $Ports) {
    $pids = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue |
        Select-Object -ExpandProperty OwningProcess -Unique
    foreach ($procId in $pids) {
        if ($procId -and $procId -gt 0) {
            Write-Host "[STOP] Stopping listener on port $port (PID $procId)..." -ForegroundColor Cyan
            Stop-Process -Id $procId -Force -ErrorAction SilentlyContinue
        }
    }
}

if (Test-Path $PidFile) {
    try {
        $entries = Get-Content -Raw $PidFile | ConvertFrom-Json
        foreach ($entry in $entries) {
            if ($entry.Pid) {
                Stop-Process -Id $entry.Pid -Force -ErrorAction SilentlyContinue
            }
        }
    } catch {
        # Ignore malformed pid file
    }
    Remove-Item $PidFile -Force -ErrorAction SilentlyContinue
}

if ($IncludeDocker) {
    Write-Host "[DOCKER] Stopping containers (docker compose down)..." -ForegroundColor Cyan
    Push-Location $RootDir
    docker compose down
    Pop-Location
}

Write-Host "[DONE] Microservices stopped." -ForegroundColor Green
