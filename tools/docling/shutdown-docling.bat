@echo off
chcp 65001 >nul
setlocal

set PORT=5100
set FOUND=

for /f "tokens=5" %%p in ('netstat -ano ^| findstr ":%PORT%" ^| findstr "LISTENING"') do (
  if not "%%p"=="0" (
    set FOUND=1
    echo 结束进程 PID=%%p ...
    taskkill /f /pid %%p >nul 2>&1
    if errorlevel 1 (
      echo   失败：可能权限不足或进程已退出
    ) else (
      echo   已结束
    )
  )
)

if not defined FOUND (
  echo 端口 %PORT% 没有监听进程，Docling 已经停了。
) else (
  echo 完成。
)

pause >nul