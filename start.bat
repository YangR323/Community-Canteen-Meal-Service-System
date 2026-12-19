@echo off
chcp 65001 >nul
set ROOT=D:\My work\Community-Canteen-Meal-Service-System

cd /d "%ROOT%"
echo [1/3] 启动中间件...
docker compose up -d
if errorlevel 1 (
    echo docker compose 失败，请先启动 Docker Desktop
    pause
    exit /b 1
)

echo [2/3] 启动后端...
start "canteen-backend" cmd /k "cd /d %ROOT%\canteen-backend && mvn.cmd spring-boot:run"

timeout /t 3 /nobreak >nul

echo [3/3] 启动前端...
if exist "%ROOT%\canteen-frontend\node_modules\vite\bin\vite.js" (
    start "canteen-frontend" cmd /k "cd /d %ROOT%\canteen-frontend && npm.cmd run dev"
) else (
    start "canteen-frontend" cmd /k "cd /d %ROOT%\canteen-frontend && npm.cmd install && npm.cmd run dev"
)

echo 全部启动完成，请等待约 20 秒后访问 http://localhost:5173/
pause
