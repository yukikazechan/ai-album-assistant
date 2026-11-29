import os
import sys
import webbrowser
import threading
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles
from fastapi.responses import FileResponse
from config import settings

app = FastAPI(title="AI Album Assistant")

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# Import and include API routers
from routers import alist, tasks, results, config, local
app.include_router(alist.router)
app.include_router(tasks.router)
app.include_router(results.router)
app.include_router(config.router, prefix="/api/config", tags=["Config"])
app.include_router(local.router)

# Shutdown endpoint for graceful termination
@app.post("/api/shutdown")
async def shutdown():
    """Gracefully shutdown the backend server"""
    import asyncio
    asyncio.get_event_loop().call_later(0.5, lambda: os._exit(0))
    return {"message": "Shutting down..."}

# Determine if running as bundled EXE or development
def get_base_path():
    """Get base path for resources - handles PyInstaller bundled mode"""
    if getattr(sys, 'frozen', False):
        # Running as compiled EXE
        return sys._MEIPASS
    return os.path.dirname(os.path.abspath(__file__))

# Static file serving for production (bundled frontend)
FRONTEND_DIR = os.path.join(get_base_path(), "frontend_dist")

if os.path.exists(FRONTEND_DIR):
    # Serve static assets (js, css, images, etc.)
    app.mount("/assets", StaticFiles(directory=os.path.join(FRONTEND_DIR, "assets")), name="assets")
    
    # SPA fallback - serve index.html for all non-API routes
    @app.get("/{path:path}")
    async def serve_spa(path: str):
        # If it's an API path, skip (already handled by routers)
        if path.startswith("api/"):
            return {"error": "Not Found"}, 404
        
        # Try to serve the exact file first
        file_path = os.path.join(FRONTEND_DIR, path)
        if os.path.isfile(file_path):
            return FileResponse(file_path)
        
        # Fallback to index.html for SPA routing
        return FileResponse(os.path.join(FRONTEND_DIR, "index.html"))
    
    @app.get("/")
    async def serve_index():
        return FileResponse(os.path.join(FRONTEND_DIR, "index.html"))
else:
    # Development mode - just API root
    @app.get("/")
    async def root():
        return {"message": "AI Album Assistant Backend is running. Frontend at http://localhost:5173"}

def open_browser():
    """Open browser after a short delay to ensure server is ready"""
    import time
    time.sleep(1.5)
    webbrowser.open("http://127.0.0.1:8000")

# Auto-open browser only when running as EXE - DISABLED to prevent unwanted popup
# if getattr(sys, 'frozen', False):
#     threading.Thread(target=open_browser, daemon=True).start()

if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="127.0.0.1", port=8000, log_level="info")
