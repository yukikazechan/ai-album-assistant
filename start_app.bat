@echo off
echo ==========================================
echo Starting AI Album Assistant...
echo ==========================================

:: Start Backend in a new window
echo Starting Backend...
cd backend
start "AI Album Backend" cmd /k "python -m uvicorn main:app --reload --host 127.0.0.1 --port 8000"
cd ..

:: Start Frontend in a new window
echo Starting Frontend...
start "AI Album Frontend" cmd /k "npm run dev"

echo ==========================================
echo Services are starting...
echo Backend API: http://127.0.0.1:8000/docs
echo Frontend UI: http://localhost:5173
echo ==========================================
pause
