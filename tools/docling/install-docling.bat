@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

where python >nul 2>&1
if errorlevel 1 (
  echo 未找到 python，请先安装 Python 3.10+ 并重开窗口
  pause >nul
  exit /b 1
)

if not exist "venv\Scripts\python.exe" (
  echo [1/2] 创建虚拟环境 venv ...
  python -m venv venv
  if errorlevel 1 goto :error
) else (
  echo [1/2] 已存在 venv，跳过
)

call "venv\Scripts\activate.bat"
echo [2/2] 安装 docling-serve 与 RapidOCR ...
pip install -i https://pypi.tuna.tsinghua.edu.cn/simple "docling-serve[ui]" "docling[rapidocr]"
if errorlevel 1 goto :error

echo.
echo 安装完成，运行 start-docling.bat 启动服务
pause >nul
exit /b 0

:error
echo.
echo 安装失败，检查 Python 与网络后重试
pause >nul
exit /b 1