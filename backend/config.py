import os
import sys
from pydantic_settings import BaseSettings

def get_app_data_dir():
    """Get the application data directory (user writable)."""
    # Check for env override (e.g. from Tauri)
    env_path = os.environ.get("APP_DATA_DIR")
    if env_path:
        return env_path

    # Portable mode verification: Try using folder next to executable
    if getattr(sys, 'frozen', False):
        exe_dir = os.path.dirname(sys.executable)
        portable_dir = os.path.join(exe_dir, "data")
        try:
            os.makedirs(portable_dir, exist_ok=True)
            # Test writability
            test_file = os.path.join(portable_dir, ".test_write")
            with open(test_file, 'w') as f:
                f.write("test")
            os.remove(test_file)
            # If successful, use this as data dir
            return portable_dir
        except Exception:
            # If not writable (e.g. Program Files), fall back to user home
            pass

    # Default to user home directory
    path = os.path.join(os.path.expanduser("~"), ".ai-album-assistant")
    
    if not os.path.exists(path):
        os.makedirs(path, exist_ok=True)
    return path

class Settings(BaseSettings):
    BACKEND_PORT: int = 8000
    ALIST_TIMEOUT: int = 120
    AI_MODEL_TIMEOUT: int = 300  # 5 minutes for large batches
    
    # Path settings (computed)
    APP_DATA_DIR: str = get_app_data_dir()

    class Config:
        env_file = ".env"

settings = Settings()
