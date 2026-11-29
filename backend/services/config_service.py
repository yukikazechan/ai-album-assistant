import json
import logging
from typing import Dict, Any, Optional
from database import SessionLocal
from models import ConfigModel

logger = logging.getLogger(__name__)

class ConfigService:
    """Database-backed configuration service using SQLite."""
    
    def __init__(self):
        self._ensure_table()
    
    def _ensure_table(self):
        """Ensure config table exists (migration)."""
        try:
            from sqlalchemy import text
            session = SessionLocal()
            try:
                # Create table if not exists (SQLite specific)
                session.execute(text("""
                    CREATE TABLE IF NOT EXISTS config (
                        key TEXT PRIMARY KEY,
                        value TEXT
                    )
                """))
                session.commit()
            except Exception as e:
                session.rollback()
                logger.warning(f"Config table migration: {e}")
            finally:
                session.close()
        except Exception as e:
            logger.error(f"Failed to ensure config table: {e}")
    
    def get(self, key: str, default: Any = None) -> Any:
        """Get a single config value by key."""
        session = SessionLocal()
        try:
            row = session.query(ConfigModel).filter(ConfigModel.key == key).first()
            if row and row.value is not None:
                return row.value
            return default
        except Exception as e:
            logger.error(f"Failed to get config '{key}': {e}")
            return default
        finally:
            session.close()
    
    def set(self, key: str, value: Any) -> bool:
        """Set a single config value by key."""
        session = SessionLocal()
        try:
            row = session.query(ConfigModel).filter(ConfigModel.key == key).first()
            if row:
                row.value = value
            else:
                row = ConfigModel(key=key, value=value)
                session.add(row)
            session.commit()
            logger.info(f"Config saved: {key}")
            return True
        except Exception as e:
            session.rollback()
            logger.error(f"Failed to set config '{key}': {e}")
            return False
        finally:
            session.close()
    
    def load_config(self) -> Dict[str, Any]:
        """Load all configuration as a dictionary (legacy compatibility)."""
        session = SessionLocal()
        try:
            rows = session.query(ConfigModel).all()
            config = {}
            for row in rows:
                config[row.key] = row.value
            return config
        except Exception as e:
            logger.error(f"Failed to load config: {e}")
            return {}
        finally:
            session.close()
    
    def save_config(self, config: Dict[str, Any]) -> bool:
        """Save configuration dictionary (legacy compatibility)."""
        success = True
        for key, value in config.items():
            if not self.set(key, value):
                success = False
        return success

config_service = ConfigService()
