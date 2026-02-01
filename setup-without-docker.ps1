# Setup & Run Local Script
# This script initializes the local PostgreSQL database and runs the backend.

Write-Host "========================================" -ForegroundColor Cyan
Write-Host "  DocuMind - Setup & Run Local" -ForegroundColor Cyan
Write-Host "========================================" -ForegroundColor Cyan
Write-Host ""

# -----------------------------------------------------------------------------
# Prerequisites Check
# -----------------------------------------------------------------------------

# Check Java
Write-Host "Checking for Java..." -ForegroundColor Yellow
if (Get-Command java -ErrorAction SilentlyContinue) {
    java -version
    Write-Host " Java found" -ForegroundColor Green
} else {
    Write-Host " Java not found. Please install JDK 17+." -ForegroundColor Red
    exit 1
}

# Helper to find psql
function Get-PsqlPath {
    if (Get-Command "psql" -ErrorAction SilentlyContinue) {
        return "psql"
    }
    
    # Check common locations
    $commonPaths = @(
        "C:\Program Files\PostgreSQL\*\bin\psql.exe",
        "C:\Program Files (x86)\PostgreSQL\*\bin\psql.exe"
    )
    
    foreach ($path in $commonPaths) {
        $found = Get-ChildItem $path -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
        if ($found) {
            return $found
        }
    }
    
    return $null
}

$PsqlCmd = Get-PsqlPath
if ($PsqlCmd) {
    Write-Host " Found PostgreSQL client: $PsqlCmd" -ForegroundColor Green
} else {
    Write-Host " 'psql' not found in PATH or common locations." -ForegroundColor Yellow
}

# -----------------------------------------------------------------------------
# Configuration
# -----------------------------------------------------------------------------

# Default Configuration
$DefaultDbHost = "localhost"
$DefaultDbPort = "5432"

# Try to detect running Postgres port
try {
    # Check if standard port 5432 is in use by postgres
    $standardPortProcess = Get-NetTCPConnection -LocalPort 5432 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    
    if ($standardPortProcess) {
        Write-Host " Detected local PostgreSQL running on standard port 5432" -ForegroundColor Green
        $DefaultDbPort = "5432"
    } else {
        # Fallback detection
        $postgresProcess = Get-Process -Name "postgres" -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($postgresProcess) {
            $connections = Get-NetTCPConnection -State Listen -OwningProcess $postgresProcess.Id -ErrorAction SilentlyContinue
            if ($connections) {
                # Ensure we get a single integer port, taking the first unique one found
                $detectedPort = $connections.LocalPort | Select-Object -Unique | Select-Object -First 1
                Write-Host " Detected local PostgreSQL running on port $detectedPort" -ForegroundColor Green
                $DefaultDbPort = $detectedPort
            }
        }
    }
} catch {
    # Ignore detection errors
}

$DefaultDbName = "ragbot"
$DefaultDbUser = "postgres"
$DefaultDbPass = "postgres"

# Prompt for configuration
Write-Host ""
Write-Host "Configure Local Database Connection:" -ForegroundColor Yellow
Write-Host "Note: If you want to use the Docker database from this project, use Port 5436." -ForegroundColor Gray
$DbHost = Read-Host "Database Host [$DefaultDbHost]"
if ([string]::IsNullOrWhiteSpace($DbHost)) { $DbHost = $DefaultDbHost }

$DbPort = Read-Host "Database Port [$DefaultDbPort]"
if ([string]::IsNullOrWhiteSpace($DbPort)) { $DbPort = $DefaultDbPort }

$DbName = Read-Host "Database Name [$DefaultDbName]"
if ([string]::IsNullOrWhiteSpace($DbName)) { $DbName = $DefaultDbName }

$DbUser = Read-Host "Database User [$DefaultDbUser]"
if ([string]::IsNullOrWhiteSpace($DbUser)) { $DbUser = $DefaultDbUser }

$DbPass = Read-Host "Database Password [$DefaultDbPass]"
if ([string]::IsNullOrWhiteSpace($DbPass)) { $DbPass = $DefaultDbPass }

# -----------------------------------------------------------------------------
# Database Initialization
# -----------------------------------------------------------------------------
Write-Host ""
Write-Host "--- Initializing Database ---" -ForegroundColor Cyan

function Invoke-PostgresQuery {
    param(
        [string]$Query,
        [string]$Database = "postgres"
    )
    
    if ($PsqlCmd) {
        $env:PGPASSWORD = $DbPass
        & $PsqlCmd -h $DbHost -p $DbPort -U $DbUser -d $Database -c $Query
        $env:PGPASSWORD = $null
        return $LASTEXITCODE
    } elseif (Get-Command "docker" -ErrorAction SilentlyContinue) {
        # Try using docker to run psql. 
        # Note: connecting to localhost from container requires host.docker.internal on Windows
        $targetHost = if ($DbHost -eq "localhost" -or $DbHost -eq "127.0.0.1") { "host.docker.internal" } else { $DbHost }
        
        # Check if postgres image exists locally to avoid long pull
        if (-not (docker images -q postgres)) {
            Write-Host "  (Pulling postgres image for client tools...)" -ForegroundColor Gray
        }
        
        docker run --rm -e PGPASSWORD=$DbPass postgres psql -h $targetHost -p $DbPort -U $DbUser -d $Database -c $Query
        return $LASTEXITCODE
    } else {
        return -1
    }
}

# 1. Create Database (if it doesn't exist)
Write-Host "Checking/Creating database '$DbName'..." -ForegroundColor Yellow

# Try to create DB
$createResult = Invoke-PostgresQuery -Query "CREATE DATABASE $DbName;" -Database "postgres"

if ($createResult -eq 0) {
    Write-Host " Database check/creation attempted." -ForegroundColor Green
} elseif ($createResult -eq -1) {
    Write-Host " 'psql' not found and Docker unavailable. Cannot create database automatically." -ForegroundColor Yellow
    Write-Host "  Please ensure the database '$DbName' exists before proceeding." -ForegroundColor White
    Read-Host "  Press Enter to continue once the database is created..."
} else {
    Write-Host " Database creation command returned an error (Exit Code: $createResult)." -ForegroundColor DarkYellow
    Write-Host " Note: This is normal if the database '$DbName' already exists." -ForegroundColor Gray
}

# 2. Run init-db.sql (Extensions)
Write-Host "Installing extensions from init-db.sql..." -ForegroundColor Yellow
if (Test-Path "init-db.sql") {
    if ($PsqlCmd) {
        $env:PGPASSWORD = $DbPass
        & $PsqlCmd -h $DbHost -p $DbPort -U $DbUser -d $DbName -f init-db.sql
        $env:PGPASSWORD = $null
    } elseif (Get-Command "docker" -ErrorAction SilentlyContinue) {
         $targetHost = if ($DbHost -eq "localhost" -or $DbHost -eq "127.0.0.1") { "host.docker.internal" } else { $DbHost }
         # Mount the current directory to access init-db.sql
         docker run --rm -v "${PWD}:/scripts" -e PGPASSWORD=$DbPass postgres psql -h $targetHost -p $DbPort -U $DbUser -d $DbName -f /scripts/init-db.sql
    }
} else {
    Write-Host " init-db.sql not found in current directory." -ForegroundColor Red
}

# -----------------------------------------------------------------------------
# Start Backend
# -----------------------------------------------------------------------------
Write-Host ""
Write-Host "--- Starting Backend ---" -ForegroundColor Cyan

# Set Environment Variables for the application
$env:DB_HOST = $DbHost
$env:DB_PORT = $DbPort
$env:DB_NAME = $DbName
$env:DB_USER = $DbUser
$env:DB_PASSWORD = $DbPass

Write-Host "Environment variables set." -ForegroundColor Green
Write-Host "DB_HOST: $env:DB_HOST"
Write-Host "DB_PORT: $env:DB_PORT"
Write-Host "DB_NAME: $env:DB_NAME"
Write-Host "DB_USER: $env:DB_USER"

Write-Host ""
Write-Host "Starting Backend (this may take a while to build the frontend)..." -ForegroundColor Cyan
Write-Host "Application will be available at http://localhost:8080" -ForegroundColor Green

# Use Maven Wrapper
if (Test-Path ".\mvnw.cmd") {
    & .\mvnw.cmd spring-boot:run
} else {
    Write-Host " mvnw.cmd not found, trying 'mvn'..." -ForegroundColor Yellow
    mvn spring-boot:run
}
