# Setup script for Docker environment
Write-Host "Starting project setup (Docker)..." -ForegroundColor Cyan

# Check Java (Optional for Docker, but good to have for local dev)
Write-Host "Checking for Java..." -ForegroundColor Yellow
if (Get-Command java -ErrorAction SilentlyContinue) {
    java -version
    Write-Host " Java found" -ForegroundColor Green
} else {
    Write-Host " Java not found. It is not strictly required for Docker, but recommended." -ForegroundColor Yellow
}

# Check Docker
Write-Host "Checking for Docker..." -ForegroundColor Yellow
if (Get-Command docker -ErrorAction SilentlyContinue) {
    docker --version
    Write-Host " Docker found" -ForegroundColor Green
} else {
    Write-Host " Docker not found. Please install Docker Desktop." -ForegroundColor Red
    exit 1
}

# Build and Start Docker Containers
Write-Host "Building and Starting Docker Containers..." -ForegroundColor Yellow
docker-compose up --build -d
if ($LASTEXITCODE -eq 0) {
    Write-Host " Containers started successfully" -ForegroundColor Green
} else {
    Write-Host " Docker Compose failed" -ForegroundColor Red
    exit 1
}

Write-Host "Setup Complete!" -ForegroundColor Cyan
Write-Host "Application URL: http://localhost:8080"
