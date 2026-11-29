@echo off
chcp 65001 >nul
echo ============================================
echo   AI Album Assistant - 打包脚本
echo ============================================
echo.

REM Check if Node.js is installed
where npm >nul 2>nul
if %ERRORLEVEL% neq 0 (
    echo [错误] 未找到 npm，请先安装 Node.js
    pause
    exit /b 1
)

REM Check if Python is installed
where python >nul 2>nul
if %ERRORLEVEL% neq 0 (
    echo [错误] 未找到 Python，请先安装 Python 3.11+
    pause
    exit /b 1
)

echo [1/4] 安装前端依赖...
call npm install
if %ERRORLEVEL% neq 0 (
    echo [错误] npm install 失败
    pause
    exit /b 1
)

echo.
echo [2/4] 构建前端...
call npm run build
if %ERRORLEVEL% neq 0 (
    echo [错误] 前端构建失败
    pause
    exit /b 1
)

echo.
echo [3/4] 安装 PyInstaller...
pip install pyinstaller --quiet
if %ERRORLEVEL% neq 0 (
    echo [错误] PyInstaller 安装失败
    pause
    exit /b 1
)

echo.
echo [4/4] 打包为 EXE...
cd backend
pip install -r requirements.txt --quiet
cd ..
pyinstaller album_assistant.spec --noconfirm
if %ERRORLEVEL% neq 0 (
    echo [错误] PyInstaller 打包失败
    pause
    exit /b 1
)

echo.
echo ============================================
echo   打包完成！
echo   EXE 文件位置: dist\AlbumAssistant.exe
echo ============================================
echo.
pause
