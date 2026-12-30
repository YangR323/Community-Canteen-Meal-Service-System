@echo off
setlocal
set "ROOT=D:\My work\Community-Canteen-Meal-Service-System"
title Canteen Launcher

cd /d "%ROOT%"
echo [1/4] Starting docker compose...
docker compose up -d
if errorlevel 1 (
    echo docker compose failed. Please start Docker Desktop first.
    pause
    exit /b 1
)

set "AI_ENABLED=true"
for /f "tokens=2 delims=:" %%A in ('findstr /b /c:"  enabled:" "%ROOT%\canteen-backend\src\main\resources\application.yml"') do set "AI_ENABLED=%%A"
if /i "%AI_ENABLED: =%"=="false" (
    echo [2/4] AI assistant disabled by ai.enabled=false. Skipping ai-service...
) else (
    echo [2/4] Starting local AI assistant service...
    where python >nul 2>nul
    if errorlevel 1 (
        echo Python was not found. The main app still works; AI panels will show unavailable.
    ) else (
        start "canteen-ai" cmd /k "cd /d %ROOT%\ai-service && python ai_server.py"
        timeout /t 2 /nobreak >nul
    )
)

echo [3/4] Starting backend...
start "canteen-backend" cmd /k "cd /d %ROOT%\canteen-backend && mvn.cmd spring-boot:run"

timeout /t 3 /nobreak >nul

echo [4/4] Starting frontend...
if exist "%ROOT%\canteen-frontend\node_modules\vite\bin\vite.js" (
    start "canteen-frontend" cmd /k "cd /d %ROOT%\canteen-frontend && npm.cmd run dev"
) else (
    start "canteen-frontend" cmd /k "cd /d %ROOT%\canteen-frontend && npm.cmd install && npm.cmd run dev"
)

echo All started. Wait about 20 seconds, then open http://localhost:5173/
pause
