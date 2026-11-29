
from fastapi import APIRouter, HTTPException, Query
from fastapi.responses import FileResponse
import os
import json
import hashlib # Added for MD5
import asyncio # Added
from typing import List, Optional
from pydantic import BaseModel
from database import SessionLocal
from models import ImageResultModel
import mimetypes
import platform
import shutil
import uuid
import time
from services.thumbnail import get_thumbnail_path

router = APIRouter(prefix="/api/local", tags=["Local FS"])

class LocalFileItem(BaseModel):
    name: str
    path: str
    is_dir: bool
    size: int
    modified: str
    # Metadata from DB
    classification: Optional[dict] = None

class FileOpRequest(BaseModel):
    paths: List[str]
    destination: Optional[str] = None

def get_drives():
    drives = []
    if platform.system() == "Windows":
        import string
        from ctypes import windll
        bitmask = windll.kernel32.GetLogicalDrives()
        for letter in string.ascii_uppercase:
            if bitmask & 1:
                drives.append(f"{letter}:\\")
            bitmask >>= 1
    else:
        drives.append("/")
    return drives

@router.post("/list")
async def list_local_dir(req: dict):
    path = req.get("path", "")
    
    # Handle root listing
    if not path or path == "/":
        drives = get_drives()
        return {
            "code": 200,
            "data": [
                {
                    "name": d,
                    "path": d,
                    "is_dir": True,
                    "size": 0,
                    "modified": ""
                } for d in drives
            ]
        }

    if not os.path.exists(path):
        return {"code": 500, "message": "Path does not exist"}

    try:
        items = []
        with os.scandir(path) as it:
            for entry in it:
                item = {
                    "name": entry.name,
                    "path": entry.path.replace("\\", "/"), # Normalize to forward slashes
                    "is_dir": entry.is_dir(),
                    "size": entry.stat().st_size if not entry.is_dir() else 0,
                    "modified": str(entry.stat().st_mtime)
                }
                items.append(item)
        
        # Optimize: Batch query DB for all files in this directory
        # Filter for images only (by extension)
        IMAGE_EXTENSIONS = {'.jpg', '.jpeg', '.png', '.gif', '.webp', '.bmp', '.tiff', '.tif', '.heic', '.heif', '.avif', '.jxl'}
        image_paths = [i["path"] for i in items if not i["is_dir"] and os.path.splitext(i["name"].lower())[1] in IMAGE_EXTENSIONS]
        
        db_map = {}
        if image_paths:
             session = SessionLocal()
             try:
                 # Find results where image_path matches any file in this dir
                 # Note: DB paths might use different separators or prefixes? 
                 # Assuming DB stores absolute paths matching filesystem or relative?
                 # Task Manager seemed to store AList paths (e.g. /E5 2/...).
                 # If Local Mode browses SAME files as AList, paths might differ (E:\ vs /E5 2/).
                 # This is a key sync issue.
                 
                 # Strategy: Since User said "Local tags directly use database", implies
                 # either he browses the SAME physical files mapped in AList, or DB stores relative paths?
                 # Let's query aggressively by filename if path fails? 
                 # For now, let's query by full path.
                 
                 results = session.query(ImageResultModel).filter(ImageResultModel.image_path.in_(image_paths)).all()
                 for r in results:
                     tags = json.loads(r.tags) if isinstance(r.tags, str) else (r.tags or [])
                     db_map[r.image_path] = {
                         "category": r.category,
                         "subcategory": r.subcategory,
                         "tags": tags,
                         "description": r.description,
                         "confidence": r.confidence
                     }
                 
                 # --- MD5 Fallback (Auto-Healing) ---
                 # Check which paths were NOT found
                 missing_paths = [p for p in image_paths if p not in db_map]
                 if missing_paths:
                     print(f"[Debug] {len(missing_paths)} files not matched by path. Trying MD5 fallback...")
                     
                     updates = []
                     for missing_path in missing_paths:
                          # Calc MD5
                          try:
                              file_md5 = None
                              # Use synchronous hashing for now, maybe optimize later?
                              if os.path.exists(missing_path):
                                  hash_md5 = hashlib.md5()
                                  with open(missing_path, "rb") as f:
                                      for chunk in iter(lambda: f.read(65536), b""):
                                          hash_md5.update(chunk)
                                  file_md5 = hash_md5.hexdigest()
                              
                              if file_md5:
                                  # Find record with this MD5
                                  res = session.query(ImageResultModel).filter(ImageResultModel.md5 == file_md5).first()
                                  if res:
                                      print(f"[Healing] Matched {missing_path} by MD5 to old path: {res.image_path}")
                                      # Update DB path
                                      res.image_path = missing_path
                                      updates.append(res)
                                      
                                      # Add to db_map
                                      tags = json.loads(res.tags) if isinstance(res.tags, str) else (res.tags or [])
                                      db_map[missing_path] = {
                                         "category": res.category,
                                         "subcategory": res.subcategory,
                                         "tags": tags,
                                         "description": res.description,
                                         "confidence": res.confidence
                                      }
                          except Exception as e:
                              print(f"[Warn] MD5 Healing failed for {missing_path}: {e}")
                     
                     if updates:
                         session.commit()
                         print(f"[Healing] Updated {len(updates)} records to new paths.")

             finally:
                 session.close()

        # Attach metadata
        for item in items:
            if item["path"] in db_map:
                item["classification"] = db_map[item["path"]]
        
        # Recursive Image Counts
        try:
            if any(i["is_dir"] for i in items):
                norm_path_slash = path.replace("\\", "/") 
                if not norm_path_slash.endswith("/"): norm_path_slash += "/"
                
                session_count = SessionLocal()
                try:
                    # Query all images starting with this path
                    stmt = session_count.query(ImageResultModel.image_path).filter(
                        ImageResultModel.image_path.like(f"{norm_path_slash}%")
                    ).all()
                    
                    counts = {}
                    len_prefix = len(norm_path_slash)
                    
                    for row in stmt:
                        if not row.image_path: continue
                        if row.image_path.startswith(norm_path_slash):
                            remainder = row.image_path[len_prefix:]
                            parts = remainder.split("/", 1)
                            if parts and parts[0]:
                                top_dir = parts[0]
                                counts[top_dir] = counts.get(top_dir, 0) + 1
                    
                    for item in items:
                        if item["is_dir"] and item["name"] in counts:
                            item["imageCount"] = counts[item["name"]]
                            
                finally:
                    session_count.close()
        except Exception as e:
            print(f"Error counting images: {e}")

        return {"code": 200, "data": items}

    except Exception as e:
        return {"code": 500, "message": str(e)}


@router.get("/file")
def get_local_file(path: str = Query(...), thumb: bool = False, size: int = 300):
    if not os.path.exists(path):
        raise HTTPException(status_code=404, detail="File not found")
    
    response_path = path
    media_type = None  # Let FileResponse auto-detect for originals
    headers = {"Cache-Control": "public, max-age=604800"}
    
    # Check file extension for special handling
    ext = os.path.splitext(path)[1].lower()
    
    if thumb:
        # Generate or retrieve thumbnail
        cached = get_thumbnail_path(path, size)
        if cached:
            response_path = cached
            media_type = "image/webp"
            headers["Content-Disposition"] = 'inline; filename="thumb.webp"'
        else:
            print(f"[Warning] Thumbnail generation failed for: {path}")
            raise HTTPException(
                status_code=500, 
                detail="Thumbnail generation failed. Original file may be too large or unsupported format."
            )
    elif ext == '.avif':
        # AVIF: WebView2 decodes slowly. Trick it by claiming this is PNG.
        # WebView selects decoder based on URL extension/filename, not actual content.
        # Since AVIF bytes will fail PNG decode, we serve as-is but lie about the type.
        # User tested: renaming .avif to .png locally makes it fast (WebView skips AVIF decoder).
        media_type = "image/png"
        base_name = os.path.splitext(os.path.basename(path))[0]
        headers["Content-Disposition"] = f'inline; filename="{base_name}.png"'
    elif ext == '.jxl':
        # JXL: WebView doesn't support JXL. Backend must transcode to JPEG for preview.
        # Pillow doesn't natively support JXL, so we use imagecodecs
        try:
            from services.thumbnail import _get_cache_dir
            from PIL import Image
            import hashlib
            import imagecodecs
            import numpy as np
            
            path_hash = hashlib.md5(path.encode()).hexdigest()
            cache_dir = _get_cache_dir()
            cached_jpeg = os.path.join(cache_dir, f"{path_hash}_full.jpg")
            
            if not os.path.exists(cached_jpeg):
                # Read JXL using imagecodecs
                print(f"[Transcode] Reading JXL with imagecodecs: {path}")
                arr = imagecodecs.imread(path)
                img = Image.fromarray(arr)
                img = img.convert("RGB")
                img.save(cached_jpeg, "JPEG", quality=95)
                print(f"[Transcode] Created JPEG cache for JXL: {path}")
            
            response_path = cached_jpeg
            media_type = "image/jpeg"
            headers["Content-Disposition"] = f'inline; filename="{os.path.basename(path)}.jpg"'
        except Exception as e:
            print(f"[Transcode Error] JXL {path}: {e}")
            # Can't display without transcoding
            raise HTTPException(status_code=500, detail=f"JXL transcoding failed: {e}")

    return FileResponse(response_path, media_type=media_type, headers=headers)

@router.post("/delete")
async def delete_files(req: FileOpRequest):
    deleted = []
    errors = []
    
    session = SessionLocal()
    try:
        for path in req.paths:
            try:
                # Normalize path for DB
                norm_path = path.replace("\\", "/")
                is_dir = os.path.isdir(path)
                
                deleted_file = False
                deleted_db = False
                
                # 1. Attempt Physical Deletion
                if os.path.exists(path):
                    if os.path.isfile(path):
                        os.remove(path)
                        deleted_file = True
                    elif is_dir:
                        shutil.rmtree(path)
                        deleted_file = True
                else:
                    print(f"File not found for deletion: {path}, attempting DB cleanup only.")
                
                # 2. Attempt Database Deletion
                try:
                    if is_dir:
                        # Delete all files starting with this prefix
                        prefix = norm_path + "/"
                        count = session.query(ImageResultModel).filter(ImageResultModel.image_path.like(f"{prefix}%")).delete(synchronize_session=False)
                        deleted_db = (count > 0)
                        print(f"Deleted {count} DB records for dir delete: {norm_path}")
                    else:
                        # Delete single file - Exact match
                        count = session.query(ImageResultModel).filter(ImageResultModel.image_path == norm_path).delete(synchronize_session=False)
                        
                        # Case-insensitive fallback
                        if count == 0:
                            from sqlalchemy import func
                            count = session.query(ImageResultModel).filter(func.lower(ImageResultModel.image_path) == norm_path.lower()).delete(synchronize_session=False)
                            if count > 0:
                                print(f"Deleted {count} DB records (case-insensitive) for: {norm_path}")
                        
                        deleted_db = (count > 0)
                        if deleted_db:
                           print(f"Deleted DB record for: {norm_path}")
                        
                except Exception as db_e:
                    print(f"DB Delete failed for {path}: {db_e}")
                    # Don't fail the whole request if DB fails but file deleted
                
                # 3. Success if either happened
                if deleted_file or deleted_db:
                    deleted.append(path)
                else:
                    # Only error if BOTH failed (e.g. file missing AND not in DB)
                    errors.append(f"File found in neither disk nor DB: {path}")

            except Exception as e:
                errors.append(f"{path}: {str(e)}")
        
        session.commit()
    except Exception as e:
        session.rollback()
        print(f"Global DB error in delete: {e}")
    finally:
        session.close()
            
    return {
        "success": len(errors) == 0,
        "deleted": deleted,
        "errors": errors,
        "message": f"Deleted {len(deleted)} files. Errors: {len(errors)}"
    }

@router.post("/move")
async def move_files(req: FileOpRequest):
    if not req.destination:
        return {"success": False, "message": "Destination required"}
        
    moved = []
    errors = []
    
    # Ensure dest exists
    if not os.path.exists(req.destination):
        try:
            os.makedirs(req.destination)
        except Exception as e:
            return {"success": False, "message": f"Failed to create destination: {str(e)}"}
            
    for path in req.paths:
        try:
            if not os.path.exists(path):
                continue
            
            is_dir = os.path.isdir(path)
            filename = os.path.basename(path)
            dest_path = os.path.join(req.destination, filename)
            
            shutil.move(path, dest_path)
            moved.append(path)
            
            # Update Database
            try:
                session = SessionLocal()
                norm_path = path.replace("\\", "/")
                norm_dest = dest_path.replace("\\", "/")
                
                if is_dir:
                    # Update all files starting with this prefix
                    prefix = norm_path + "/"
                    objs = session.query(ImageResultModel).filter(ImageResultModel.image_path.like(f"{prefix}%")).all()
                    count = 0
                    for obj in objs:
                        obj.image_path = norm_dest + obj.image_path[len(norm_path):]
                        count += 1
                    session.commit()
                    print(f"Updated {count} DB records for dir move: {norm_path} -> {norm_dest}")
                else:
                    obj = session.query(ImageResultModel).filter(ImageResultModel.image_path == norm_path).first()
                    if obj:
                        obj.image_path = norm_dest
                        session.commit()
                        print(f"Updated DB record for file move: {norm_path} -> {norm_dest}")
                session.close()

            except Exception as db_e:
                print(f"DB Update failed for {path}: {db_e}")
                
        except Exception as e:
            errors.append(f"{path}: {str(e)}")
            
    return {
        "success": len(errors) == 0,
        "moved": moved,
        "errors": errors,
        "message": f"Moved {len(moved)} files"
    }

@router.post("/copy")
async def copy_files(req: FileOpRequest):
    if not req.destination:
        return {"success": False, "message": "Destination required"}
        
    copied = []
    errors = []
    
    # Ensure dest exists
    if not os.path.exists(req.destination):
        try:
            os.makedirs(req.destination)
        except Exception as e:
            return {"success": False, "message": f"Failed to create destination: {str(e)}"}
            
    session = SessionLocal()
    try:
        for path in req.paths:
            try:
                if not os.path.exists(path):
                    continue
                filename = os.path.basename(path)
                dest_path = os.path.join(req.destination, filename)
                norm_path = path.replace("\\", "/")
                norm_dest = dest_path.replace("\\", "/")
                is_dir = os.path.isdir(path)
                
                if is_dir:
                    if os.path.exists(dest_path):
                         # If dest dir exists, maybe merge? For now default copytree behavior (might fail if exists)
                         # shutil.copytree default dirs_exist_ok=False. 
                         # Let's assume user knows or use dirs_exist_ok=True if needed.
                         pass
                    shutil.copytree(path, dest_path, dirs_exist_ok=True)
                else:
                    shutil.copy2(path, dest_path)
                copied.append(path)
                
                # Update Database - Sync Copy
                try:
                    from models import ImageResult, ClassificationResult # Ensure imports 
                    # Actually we need to copy existing DB rows.
                    
                    if is_dir:
                        prefix = norm_path + "/"
                        objs = session.query(ImageResultModel).filter(ImageResultModel.image_path.like(f"{prefix}%")).all()
                        count = 0
                        for obj in objs:
                            # Create new object with new path
                            new_sub_path = norm_dest + obj.image_path[len(norm_path):]
                            new_obj = ImageResultModel(
                                id=str(uuid.uuid4()), # New UUID
                                image_path=new_sub_path,
                                task_id=obj.task_id, # Keep task? Or maybe None? Keep for trace.
                                status=obj.status,
                                tags=obj.tags,
                                category=obj.category,
                                subcategory=obj.subcategory,
                                description=obj.description,
                                confidence=obj.confidence,
                                processed_at=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
                            )
                            session.add(new_obj)
                            count += 1
                        print(f"Copied {count} DB records for dir copy: {norm_path} -> {norm_dest}")
                    else:
                        obj = session.query(ImageResultModel).filter(ImageResultModel.image_path == norm_path).first()
                        if obj:
                            new_obj = ImageResultModel(
                                id=str(uuid.uuid4()),
                                image_path=norm_dest,
                                task_id=obj.task_id,
                                status=obj.status,
                                tags=obj.tags,
                                category=obj.category,
                                subcategory=obj.subcategory,
                                description=obj.description,
                                confidence=obj.confidence,
                                processed_at=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
                            )
                            session.add(new_obj)
                            print(f"Copied DB record for file copy: {norm_path} -> {norm_dest}")
                            
                except Exception as db_e:
                    print(f"DB Copy failed for {path}: {db_e}")
                    
            except Exception as e:
                errors.append(f"{path}: {str(e)}")
        
        session.commit()
    except Exception as e:
        session.rollback()
        print(f"Global DB error in copy: {e}")
    finally:
        session.close()
            
    return {
        "success": len(errors) == 0,
        "copied": copied,
        "errors": errors,
        "message": f"Copied {len(copied)} files"
    }

class MetadataUpdateRequest(BaseModel):
    path: str
    tags: Optional[List[str]] = None
    category: Optional[str] = None
    subcategory: Optional[str] = None
    description: Optional[str] = None
    nsfw: Optional[float] = None # Maps to confidence

@router.post("/metadata/update")
async def update_metadata(req: MetadataUpdateRequest):
    session = SessionLocal()
    try:
        # Normalize path
        norm_path = req.path.replace("\\", "/")
        
        # Try exact match first
        obj = session.query(ImageResultModel).filter(ImageResultModel.image_path == norm_path).first()
        
        # If not found, try case-insensitive match (for Windows path issues)
        if not obj:
            from sqlalchemy import func
            obj = session.query(ImageResultModel).filter(func.lower(ImageResultModel.image_path) == norm_path.lower()).first()
            if obj:
                print(f"[Metadata] Found case-insensitive match: {obj.image_path} for {norm_path}")

        if not obj:
            # Create new record if not exists
            obj = ImageResultModel(image_path=norm_path, status="manual")
            session.add(obj)
        
        if req.tags is not None:
            obj.tags = json.dumps(req.tags, ensure_ascii=False)
        if req.category is not None:
            obj.category = req.category
        if req.subcategory is not None:
            obj.subcategory = req.subcategory
        if req.description is not None:
            obj.description = req.description
        if req.nsfw is not None:
            obj.confidence = req.nsfw
            
        session.commit()
        return {"success": True}
    except Exception as e:
        session.rollback()
        return {"success": False, "message": str(e)}
    finally:
        session.close()
