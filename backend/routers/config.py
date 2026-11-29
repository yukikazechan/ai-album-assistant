from fastapi import APIRouter, HTTPException
from pydantic import BaseModel
from typing import Dict, Any, Optional
from services.config_service import config_service

router = APIRouter()

class AIConfig(BaseModel):
    provider: Optional[str] = None
    baseUrl: Optional[str] = None
    apiKey: Optional[str] = None
    model: Optional[str] = None
    customHeaders: Optional[Dict[str, str]] = None

class ClassifySettingsPayload(BaseModel):
    batchSize: Optional[int] = None
    thumbSize: Optional[int] = None
    outputAlbums: Optional[bool] = None
    outputSidecar: Optional[bool] = None
    albumsRoot: Optional[str] = None
    subcategory: Optional[bool] = None
    subcategoryDepth: Optional[int] = None
    lastSelectedPath: Optional[str] = None
    skipProcessed: Optional[bool] = None
    customPrompt: Optional[str] = None
    concurrency: Optional[int] = None
    copyConcurrency: Optional[int] = None
    generateReadme: Optional[bool] = None
    language: Optional[str] = None
    sourceMode: Optional[str] = None
    nsfwThreshold: Optional[float] = None
    fastMode: Optional[bool] = None
    # Source fields for prompt generation
    categories: Optional[str] = None
    subcategoryHints: Optional[str] = None
    tagHints: Optional[str] = None

@router.get("/")
def get_full_config():
    """Get full configuration from database"""
    return {
        "success": True, 
        "data": {
            "ai": config_service.get("ai", {}),
            "settings": config_service.get("settings", {})
        }
    }

@router.get("/ai")
def get_ai_config():
    """Get saved AI configuration"""
    return config_service.get("ai", {})

@router.post("/ai")
def save_ai_config(config: AIConfig):
    """Save AI configuration to database"""
    current_ai = config_service.get("ai", {})
    
    # Update only provided fields
    for field, value in config.model_dump(exclude_none=True).items():
        current_ai[field] = value
    
    success = config_service.set("ai", current_ai)
    if not success:
        raise HTTPException(status_code=500, detail="Failed to save AI configuration")
    
    return {"success": True, "config": current_ai}

@router.get("/settings")
def get_settings():
    """Get saved classification settings from database"""
    return {"success": True, "data": config_service.get("settings", {})}

@router.post("/settings")
def save_settings(payload: ClassifySettingsPayload):
    """Save classification settings to database"""
    current_settings = config_service.get("settings", {})
    
    # Update only provided fields
    for field, value in payload.model_dump(exclude_none=True).items():
        current_settings[field] = value
    
    success = config_service.set("settings", current_settings)
    if not success:
        raise HTTPException(status_code=500, detail="Failed to save settings")
    
    return {"success": True, "settings": current_settings}

class ModelsRequest(BaseModel):
    baseUrl: str
    apiKey: str

@router.post("/models")
def fetch_models(req: ModelsRequest):
    """Proxy request to fetch available models from external API"""
    import httpx
    
    try:
        # Determine API type based on baseUrl
        base_url = req.baseUrl.rstrip('/')
        
        # Gemini API detection
        if 'generativelanguage.googleapis.com' in base_url or 'google' in base_url.lower():
            # Gemini uses different endpoint
            url = f"{base_url}/v1beta/models?key={req.apiKey}"
            with httpx.Client(timeout=30) as client:
                resp = client.get(url)
                if resp.status_code == 200:
                    data = resp.json()
                    models = [
                        {"id": m.get("name", "").replace("models/", ""), "name": m.get("displayName", m.get("name", "")), "provider": "gemini"}
                        for m in data.get("models", [])
                        if "generateContent" in str(m.get("supportedGenerationMethods", []))
                    ]
                    return {"success": True, "data": models}
                else:
                    return {"success": False, "error": f"API error: {resp.status_code}"}
        else:
            # OpenAI-compatible API
            url = f"{base_url}/models"
            headers = {"Authorization": f"Bearer {req.apiKey}"}
            with httpx.Client(timeout=30) as client:
                resp = client.get(url, headers=headers)
                if resp.status_code == 200:
                    data = resp.json()
                    models = [
                        {"id": m.get("id", ""), "name": m.get("id", ""), "provider": "openai"}
                        for m in data.get("data", [])
                    ]
                    return {"success": True, "data": models}
                else:
                    return {"success": False, "error": f"API error: {resp.status_code}"}
    except Exception as e:
        return {"success": False, "error": str(e)}

