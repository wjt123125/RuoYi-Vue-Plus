@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

if not exist "venv\Scripts\activate.bat" (
  echo 未找到 venv，请先运行 install-docling.bat
  pause >nul
  exit /b 1
)

rem 国内网络走 HuggingFace 镜像，首次启动会自动下载模型
set HF_ENDPOINT=https://hf-mirror.com
rem 允许下发 ocr_custom_config（坏文本层替换依赖它），不开服务端会拒绝
set DOCLING_SERVE_ALLOW_CUSTOM_OCR_CONFIG=true
rem 输出被管道接管时 Python 默认用 GBK，日志里的 emoji 会直接抛 UnicodeEncodeError
set PYTHONIOENCODING=utf-8
set PYTHONUTF8=1
call "venv\Scripts\activate.bat"

echo Docling Serve 启动中：http://127.0.0.1:5100    按 Ctrl+C 停止
docling-serve run --host 127.0.0.1 --port 5100
pause >nul