# Quick Start Script for React Frontend

Write-Host "========================================" -ForegroundColor Cyan
Write-Host "  Confluence Knowledge Bot - React Setup" -ForegroundColor Cyan
Write-Host "========================================" -ForegroundColor Cyan
Write-Host ""

# Check if Node.js is installed
Write-Host "Checking for Node.js..." -ForegroundColor Yellow
try {
    $nodeVersion = node --version
    Write-Host "✓ Node.js found: $nodeVersion" -ForegroundColor Green
} catch {
    Write-Host "✗ Node.js not found. Please install Node.js v18.18.0 or higher from https://nodejs.org/" -ForegroundColor Red
    exit 1
}

# Check if npm is installed
Write-Host "Checking for npm..." -ForegroundColor Yellow
try {
    $npmVersion = npm --version
    Write-Host "✓ npm found: $npmVersion" -ForegroundColor Green
} catch {
    Write-Host "✗ npm not found." -ForegroundColor Red
    exit 1
}

Write-Host ""
Write-Host "Choose an option:" -ForegroundColor Cyan
Write-Host "1. Development Mode (React dev server + Spring Boot)" -ForegroundColor White
Write-Host "2. Production Build (Integrated with Spring Boot)" -ForegroundColor White
Write-Host "3. Install Dependencies Only" -ForegroundColor White
$choice = Read-Host "Enter your choice (1-3)"

switch ($choice) {
    "1" {
        Write-Host ""
        Write-Host "========================================" -ForegroundColor Cyan
        Write-Host "  Starting Development Mode" -ForegroundColor Cyan
        Write-Host "========================================" -ForegroundColor Cyan
        
        # Install frontend dependencies
        Write-Host ""
        Write-Host "Installing React dependencies..." -ForegroundColor Yellow
        Set-Location frontend
        npm install
        
        if ($LASTEXITCODE -eq 0) {
            Write-Host "✓ Dependencies installed successfully" -ForegroundColor Green
            
            Write-Host ""
            Write-Host "========================================" -ForegroundColor Cyan
            Write-Host "  Next Steps:" -ForegroundColor Cyan
            Write-Host "========================================" -ForegroundColor Cyan
            Write-Host ""
            Write-Host "1. Keep this terminal open and run:" -ForegroundColor Yellow
            Write-Host "   npm start" -ForegroundColor White
            Write-Host ""
            Write-Host "2. Open a NEW terminal and run:" -ForegroundColor Yellow
            Write-Host "   cd .." -ForegroundColor White
            Write-Host "   mvn spring-boot:run" -ForegroundColor White
            Write-Host ""
            Write-Host "3. Access the app at:" -ForegroundColor Yellow
            Write-Host "   http://localhost:3000" -ForegroundColor White
            Write-Host ""
            
            $startNow = Read-Host "Do you want to start the React dev server now? (y/n)"
            if ($startNow -eq "y") {
                npm start
            }
        } else {
            Write-Host "✗ Failed to install dependencies" -ForegroundColor Red
            exit 1
        }
    }
    
    "2" {
        Write-Host ""
        Write-Host "========================================" -ForegroundColor Cyan
        Write-Host "  Building Production Application" -ForegroundColor Cyan
        Write-Host "========================================" -ForegroundColor Cyan
        
        Write-Host ""
        Write-Host "Building with Maven (this may take a few minutes)..." -ForegroundColor Yellow
        Set-Location ..
        mvn clean package
        
        if ($LASTEXITCODE -eq 0) {
            Write-Host ""
            Write-Host "✓ Build completed successfully!" -ForegroundColor Green
            Write-Host ""
            Write-Host "========================================" -ForegroundColor Cyan
            Write-Host "  To run the application:" -ForegroundColor Cyan
            Write-Host "========================================" -ForegroundColor Cyan
            Write-Host ""
            Write-Host "java -jar target/spring-boot-rag-bot-0.0.1-SNAPSHOT.jar" -ForegroundColor White
            Write-Host ""
            Write-Host "Then access at: http://localhost:8080" -ForegroundColor Yellow
            Write-Host ""
            
            $runNow = Read-Host "Do you want to run the application now? (y/n)"
            if ($runNow -eq "y") {
                java -jar target/spring-boot-rag-bot-0.0.1-SNAPSHOT.jar
            }
        } else {
            Write-Host "✗ Build failed" -ForegroundColor Red
            exit 1
        }
    }
    
    "3" {
        Write-Host ""
        Write-Host "Installing React dependencies..." -ForegroundColor Yellow
        Set-Location frontend
        npm install
        
        if ($LASTEXITCODE -eq 0) {
            Write-Host "✓ Dependencies installed successfully" -ForegroundColor Green
            Write-Host ""
            Write-Host "You can now:" -ForegroundColor Yellow
            Write-Host "- Run 'npm start' for development mode" -ForegroundColor White
            Write-Host "- Run 'mvn clean package' from the root directory for production build" -ForegroundColor White
        } else {
            Write-Host "✗ Failed to install dependencies" -ForegroundColor Red
            exit 1
        }
    }
    
    default {
        Write-Host "Invalid choice. Exiting." -ForegroundColor Red
        exit 1
    }
}

Write-Host ""
Write-Host "========================================" -ForegroundColor Cyan
Write-Host "  Setup Complete!" -ForegroundColor Green
Write-Host "========================================" -ForegroundColor Cyan
