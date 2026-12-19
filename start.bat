@echo off
setlocal
set "ROOT=D:\My work\Community-Canteen-Meal-Service-System"
title Canteen Launcher

cd /d "%ROOT%"
echo [1/3] Starting docker compose...
docker compose up -d
if errorlevel 1 (
    echo docker compose failed. Please start Docker Desktop first.
    pause
    exit /b 1
)

echo [2/3] Starting backend...
start "canteen-backend" cmd /k "cd /d %ROOT%\canteen-backend && mvn.cmd spring-boot:run"

timeout /t 3 /nobreak >nul

echo [3/3] Starting frontend...
if exist "%ROOT%\canteen-frontend\node_modules\vite\bin\vite.js" (
    start "canteen-frontend" cmd /k "cd /d %ROOT%\canteen-frontend && npm.cmd run dev"
) else (
    start "canteen-frontend" cmd /k "cd /d %ROOT%\canteen-frontend && npm.cmd install && npm.cmd run dev"
)

echo All started. Wait about 20 seconds, then open http://localhost:5173/
pause
