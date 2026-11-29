#!/bin/bash

echo "=========================================="
echo "Starting AI Album Assistant..."
echo "=========================================="

# Function to kill background processes on exit
cleanup() {
    echo "Stopping services..."
    kill $BACKEND_PID
    kill $FRONTEND_PID
    exit
}

# Trap SIGINT (Ctrl+C)
trap cleanup SIGINT

# Start Backend
echo "Starting Backend..."
cd backend
python3 -m uvicorn main:app --reload --host 127.0.0.1 --port 8000 &
BACKEND_PID=$!
cd ..

# Start Frontend
echo "Starting Frontend..."
npm run dev &
FRONTEND_PID=$!

echo "=========================================="
echo "Services running with PIDs: Backend=$BACKEND_PID, Frontend=$FRONTEND_PID"
echo "Backend API: http://127.0.0.1:8000/docs"
echo "Frontend UI: http://localhost:5173"
echo "Press Ctrl+C to stop all services."
echo "=========================================="

# Wait for processes
wait
