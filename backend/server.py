import os
import sys

# Add extraction path to sys.path for PyInstaller frozen mode
if getattr(sys, 'frozen', False):
    # Running as bundled EXE
    base_path = sys._MEIPASS
    if base_path not in sys.path:
        sys.path.insert(0, base_path)
else:
    base_path = os.path.dirname(os.path.abspath(__file__))

import uvicorn
try:
    from backend.main import app
except ImportError:
    from main import app

def run():
    print("Starting Backend Server on 8000...")
    uvicorn.run(app, host="127.0.0.1", port=8000, log_level="info")

if __name__ == "__main__":
    run()

