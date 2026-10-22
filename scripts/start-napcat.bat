@echo off
chcp 65001 >nul
setlocal
title NapCat 启动器

REM NapCat 解压位置（默认 E:\tools\napcat）
set "NAPCAT_HOME=E:\tools\napcat\napcat"

if not exist "%NAPCAT_HOME%\launcher.bat" (
  echo [错误] 找不到 NapCat: %NAPCAT_HOME%\launcher.bat
  echo        请确认 NapCat 解压在 E:\tools\napcat
  pause
  exit /b 1
)

REM 已经在运行就不重复启动
netstat -ano | findstr ":3001 " | findstr "LISTENING" >nul
if not errorlevel 1 (
  echo [提示] 3001 端口已在监听，NapCat 可能已经在运行，无需重复启动。
  timeout /t 3 >nul
  exit /b 0
)

REM 注入 QQ 进程需要管理员权限；没有就提权重开自己
net session >nul 2>&1
if errorlevel 1 (
  echo 正在请求管理员权限...
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
  exit /b
)

echo.
echo ============================================================
echo   正在启动 NapCat + QQ
echo   首次/退出后启动会弹出二维码，用手机 QQ 扫码登录小号
echo   登录成功后本窗口会显示 OneBot 服务监听 127.0.0.1:3001
echo   关闭本窗口即结束 NapCat
echo ============================================================
echo.

cd /d "%NAPCAT_HOME%"
call launcher.bat %*

echo.
echo NapCat 已退出。
pause
