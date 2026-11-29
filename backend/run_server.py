"""
Entry point for PyInstaller bundled application.
Starts the Uvicorn server with the FastAPI app.
"""
import os
import sys

# Ensure we can import from the correct location
if getattr(sys, 'frozen', False):
    # Running as bundled EXE
    os.chdir(os.path.dirname(sys.executable))
else:
    os.chdir(os.path.dirname(os.path.abspath(__file__)))

# Create data directory if it doesn't exist
os.makedirs('data', exist_ok=True)

import uvicorn
from main import app

if __name__ == "__main__":
    print("=" * 50)
    print("  AI Album Assistant")
    print("  访问地址: http://127.0.0.1:8000")
    print("=" * 50)
    print()
    
    uvicorn.run(
        app,
        host="127.0.0.1",
        port=8000,
        log_level="info",
    )
