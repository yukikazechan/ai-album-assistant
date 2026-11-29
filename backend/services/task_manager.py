import asyncio
import uuid
import time
import json
import os
import datetime
import platform
import base64
import mimetypes
import shutil
import re
from typing import Dict, List, Optional
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from schemas import (
    TaskStatus, TaskResponse, TaskProgress, StartTaskRequest, ScanRequest,
    ImageResult, ClassificationResult, AListConfigPayload, TaskMode
)
from services.alist import alist_client
from services.ai import ai_client

import logging
# Database imports
from database import SessionLocal, engine, Base
from models import TaskModel, ImageResultModel
from utils_db import task_to_schema, result_to_schema
from sqlalchemy.orm import Session
from sqlalchemy import select, or_, and_, desc, true, func
from routers.local import get_drives # Reuse listing logic if possible, or just os.walk

# 创建表 / Create tables
Base.metadata.create_all(bind=engine)

logger = logging.getLogger(__name__)

# 持久化文件路径已被数据库取代
# DATA_DIR = ...
# TASKS_FILE = ...

# 支持的图片扩展名 / Supported image extensions
IMAGE_EXTENSIONS = {"jpg", "jpeg", "png", "webp", "bmp", "gif", "avif", "heic", "heif", "jxl", "tiff", "tif"}

class TaskManager:
    def __init__(self):
        self.tasks: Dict[str, TaskResponse] = {}
        # self.results: Dict[str, List[ImageResult]] = {} # Results are loaded lazily or kept minimal
        self.results: Dict[str, List[ImageResult]] = defaultdict(list) 
        self.task_data: Dict[str, dict] = {}  # task_id -> {files: [...], config: {...}}
        self._stop_events: Dict[str, asyncio.Event] = {}
        self._pause_events: Dict[str, asyncio.Event] = defaultdict(lambda: asyncio.Event())
        self.readme_buffers: Dict[str, Dict[str, str]] = {} # task_id -> folder_path -> content
        self._load_data()

    def _ensure_data_dir(self):
        """确保数据目录存在"""
        data_dir = os.path.join(DATA_DIR, "data")
        if not os.path.exists(data_dir):
            os.makedirs(data_dir)

    def _load_data(self):
        """从数据库加载数据 / Load data from database"""
        session = SessionLocal()
        try:
            # Migration: Ensure columns exist
            from sqlalchemy import text
            
            # Migration 1: 'size' column
            try:
                session.execute(text("ALTER TABLE results ADD COLUMN size INTEGER DEFAULT 0"))
                session.commit()
                print("[INFO] Migrated database: Added 'size' column to results")
            except Exception:
                session.rollback()
            
            # Migration 2: 'config' column in tasks
            try:
                session.execute(text("ALTER TABLE tasks ADD COLUMN config JSON"))
                session.commit()
                print("[INFO] Migrated database: Added 'config' column to tasks")
            except Exception:
                session.rollback()

            # Migration 3: 'md5' column in results
            try:
                session.execute(text("ALTER TABLE results ADD COLUMN md5 TEXT"))
                # Add index if possible? SQLite 'CREATE INDEX' needs separate statement.
                # session.execute(text("CREATE INDEX ix_results_md5 ON results (md5)"))
                session.commit()
                print("[INFO] Migrated database: Added 'md5' column to results")
            except Exception:
                session.rollback()

        except Exception as e:
            print(f"[Warning] DB Migration check failed: {e}")
            session.rollback()

        try:
            tasks = session.query(TaskModel).all()
            for task_model in tasks:
                task = task_to_schema(task_model)
                
                # Check for zombie tasks
                if task.status in [TaskStatus.RUNNING, TaskStatus.SCANNING]:
                    # Downgrade to PAUSED instead of ERROR for persistence
                    if task_model.config: # Check if config exists
                        task_model.status = TaskStatus.PAUSED.value
                        task.status = TaskStatus.PAUSED
                        # Restore config to memory
                        self.task_data[task.taskId] = {"config": task_model.config}
                    else:
                        task_model.status = TaskStatus.ERROR
                        task_model.error = "Service restarted, task interrupted (No Config)"
                        task.status = TaskStatus.ERROR
                        task.error = "Service restarted, task interrupted (No Config)"
                        
                # Always restore paused tasks config if not already loaded
                if task.status == TaskStatus.PAUSED and task_model.config:
                     self.task_data[task.taskId] = {"config": task_model.config}

                # Load into memory
                if task.taskId not in self.task_data:
                    self.task_data[task.taskId] = {}

                # Initialize control events
                self._stop_events[task.taskId] = asyncio.Event()
                self._pause_events[task.taskId] = asyncio.Event()

                self.tasks[task.taskId] = task
            
            session.commit()
            print(f"[INFO] Loaded {len(self.tasks)} tasks from database")
        except Exception as e:
            print(f"Error loading tasks: {e}")
        finally:
            session.close()

    def _save_data(self):
        """保存任务状态到数据库 (仅更新 Task) / Save tasks to DB"""
        # Batch update all tasks (Simplified for migration)
        # In future, use granular updates
        session = SessionLocal()
        try:
            for tid, task in self.tasks.items():
                model = session.query(TaskModel).filter(TaskModel.id == tid).first()
                if not model:
                     model = TaskModel(id=tid)
                
                model.status = task.status.value
                model.start_time = task.startTime
                model.total = task.progress.total
                model.processed = task.progress.processed
                model.successful = task.progress.successful
                model.failed = task.progress.failed
                model.percentage = task.progress.percentage
                model.current_batch = task.currentBatch
                model.total_batches = task.totalBatches
                model.error = task.error
                
                session.merge(model)
            session.commit()
        except Exception as e:
            logger.error(f"Failed to save tasks: {e}")
        finally:
            session.close()

    def _add_result_db(self, task_id: str, result: ImageResult):
        """添加结果到数据库 / Add result to DB (UPSERT: Update if exists, Insert if new)"""
        session = SessionLocal()
        try:
            # UPSERT: Check if record with same path exists
            existing = session.query(ImageResultModel).filter(
                ImageResultModel.image_path == result.imagePath
            ).first()
            
            if existing:
                # Update existing record
                # CRITICAL: Sync ID so memory object matches DB record (Fix status update failure)
                result.id = existing.id
                existing.task_id = task_id
                existing.thumb_url = result.thumbUrl
                existing.status = result.status
                existing.processed_at = result.processedAt
                existing.category = result.classification.category if result.classification else None
                existing.subcategory = result.classification.subcategory if result.classification else None
                existing.tags = result.classification.tags if result.classification and result.classification.tags else []
                existing.description = result.classification.description if result.classification else None
                existing.confidence = result.classification.confidence if result.classification else 0.0
                existing.size = result.size
                existing.md5 = result.md5 or existing.md5  # Keep old MD5 if new is None
                session.commit()
                logger.info(f"[UPSERT] Updated existing record for: {result.imagePath}")
            else:
                # Insert new record
                model = ImageResultModel(
                    id=result.id,
                    task_id=task_id,
                    image_path=result.imagePath,
                    thumb_url=result.thumbUrl,
                    status=result.status,
                    processed_at=result.processedAt,
                    category=result.classification.category if result.classification else None,
                    subcategory=result.classification.subcategory if result.classification else None,
                    tags=result.classification.tags if result.classification and result.classification.tags else [],
                    description=result.classification.description if result.classification else None,
                    confidence=result.classification.confidence if result.classification else 0.0,
                    size=result.size,
                    md5=result.md5
                )
                session.add(model)
                session.commit()
        except Exception as e:
             logger.error(f"Failed to add/update result: {e}")
        finally:
            session.close()


    def _init_task(self, task_id: str):
        self.tasks[task_id] = TaskResponse(
            taskId=task_id,
            status=TaskStatus.IDLE,
            progress=TaskProgress(total=0, processed=0, successful=0, failed=0, percentage=0.0),
            startTime=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
        )
        self.results[task_id] = []
        # 初始化为未暂停状态 / Initialize as unpaused
        self._pause_events[task_id].set()
        
        # Save to DB initial state
        session = SessionLocal()
        try:
            model = TaskModel(
                id=task_id,
                status=TaskStatus.IDLE.value,
                start_time=self.tasks[task_id].startTime
            )
            # Persist Config if available (for StartTaskRequest mostly)
            # We need to know if it's a StartTaskRequest or ScanRequest? 
            # Usually _init_task is called by them.
            # Let the caller update the config.
            session.add(model)
            session.commit()
        except Exception as e:
            logger.error(f"Failed to init task data: {e}")
        finally:
            session.close()

    async def _recursive_scan(self, config: AListConfigPayload, path: str, file_list: List[dict], depth: int = 10, exclude_names: List[str] = None):
        """递归扫描目录 (支持 AList 和 Local) / Recursive scan (Supports AList & Local)"""
        if depth < 0:
            return
            
        if exclude_names == None:
            exclude_names = ["$RECYCLE.BIN", "System Volume Information", "node_modules", ".git", "__pycache__"]
            
        try:
            items = []
            
            # 区分数据源 / Distinguish source
            source = getattr(config, 'source', 'alist') # Default to alist
            
            # Auto-detect local path (Windows Drive Letter)
            if platform.system() == "Windows" and re.match(r'^[a-zA-Z]:', path):
                source = 'local'
            
            if source == 'local':
                # Local Scan Logic
                if not os.path.exists(path) and path != '/':
                    return # Path does not exist, and it's not the root for drive listing
                
                if path == '/':
                     # Use get_drives logic or manual
                     if platform.system() == "Windows":
                         import string
                         drives = [f"{d}:/" for d in string.ascii_uppercase if os.path.exists(f"{d}:")]
                         for drive in drives:
                             # Fake directory item
                             items.append({"name": drive.rstrip('/'), "path": drive, "is_dir": True})
                     else:
                         # Simplified for Linux/macOS root
                         if os.path.exists('/'):
                             items.append({"name": "Root", "path": "/", "is_dir": True})
                else:
                    try:
                        with os.scandir(path) as it:
                            for entry in it:
                                items.append({
                                    "name": entry.name,
                                    "path": entry.path.replace('\\', '/'), # Normalize path separators
                                    "is_dir": entry.is_dir(),
                                    "size": entry.stat().st_size if not entry.is_dir() else 0,
                                    "modified": str(entry.stat().st_mtime)
                                })
                    except PermissionError:
                         logger.warning(f"Permission denied for local path: {path}")
                         pass # Skip permission denied
                    except FileNotFoundError:
                         logger.warning(f"Local path not found: {path}")
                         pass
                             
            else:
                # AList Scan Logic
                res = await alist_client.list_dir(config.server, config.token, path)
                if not res["success"] or not res["data"] or not res["data"].get("content"):
                    return
                # Convert AList items to standard format
                for item in res["data"]["content"]:
                     items.append({
                         "name": item["name"],
                         "path": f"{path.rstrip('/')}/{item['name']}", # AList paths are constructed
                         "is_dir": item["is_dir"],
                         "size": item.get("size", 0),
                         "modified": item.get("modified", ""),
                         "thumb": item.get("thumb")
                     })

            # Process Items
            for item in items:
                # Check for excluded names
                if item["name"] in exclude_names:
                    continue

                if item["is_dir"]:
                    # 递归进入子目录 / Recursively enter subdirectory
                    # For local, item['path'] is absolute. For AList, we constructed it.
                    sub_path = item['path']
                    await self._recursive_scan(config, sub_path, file_list, depth - 1, exclude_names)
                else:
                    # 检查是否是图片 / Check if it's an image
                    ext = item["name"].split(".")[-1].lower() if "." in item["name"] else ""
                    if ext in IMAGE_EXTENSIONS:
                        file_list.append({
                            "path": item['path'],
                            "thumb": item.get("thumb", ""), # Local might lack thumb url here, handled later?
                            "name": item["name"],
                            "size": item.get("size", 0),
                            "modified": item.get("modified", "")
                        })
        except Exception as e:
            print(f"扫描目录失败 {path}: {e}")

    async def scan_directory(self, request: ScanRequest) -> TaskResponse:
        """扫描目录（递归） / Scan directory (recursive)"""
        task_id = str(uuid.uuid4())
        self._init_task(task_id)
        self.tasks[task_id].status = TaskStatus.SCANNING
        
        file_list = []

        try:
            for path in request.paths:
                # 递归扫描所有子目录 / Recursively scan all subdirectories
                await self._recursive_scan(
                    request.alist, # Pass entire config object
                    path, 
                    file_list
                )
            
            # Save task first to satisfy Foreign Key constraint
            # Save config for ScanRequest too? Maybe.
            self.task_data[task_id] = {"files": file_list, "config": request.model_dump() if hasattr(request, 'model_dump') else None}
            self._save_data() # Update Task status
            
            # Persist Config to DB
            session = SessionLocal()
            try:
                tm = session.query(TaskModel).filter(TaskModel.id == task_id).first()
                if tm:
                    tm.config = request.model_dump() if hasattr(request, 'model_dump') else None
                    session.commit()
            except Exception:
                session.close() # fail silent
            
            # Index to DB (Turn Scan into Indexing)
            session = SessionLocal()
            try:
                # 1. Loading existing paths
                existing_paths = set(p[0] for p in session.query(ImageResultModel.image_path).all())
                # Normalize existing paths
                existing_paths = {p.replace("\\", "/") for p in existing_paths if p}
                
                new_objects = []
                print(f"[Scan] Found {len(file_list)} files. Checking against {len(existing_paths)} existing records.")
                
                for f in file_list:
                    f_path = f["path"] # Full path
                    if not f_path: continue
                    
                    # Normalize path
                    norm_path = f_path.replace("\\", "/")
                    
                    if norm_path not in existing_paths:
                        obj = ImageResultModel(
                            id=str(uuid.uuid4()),
                            task_id=task_id,
                            image_path=norm_path, # Ensure stored as forward slash
                            status="new",
                            processed_at=str(datetime.datetime.now()) # Ensure String
                        )
                        new_objects.append(obj)
                        existing_paths.add(norm_path) # Prevent duplicates within this batch
                
                if new_objects:
                    # Bulk save is faster
                    session.bulk_save_objects(new_objects)
                    session.commit()
                    print(f"[Scan] Indexed {len(new_objects)} new files to DB.")
                
            except Exception as e:
                print(f"[Scan] Failed to index files: {e}")
                session.rollback()
            finally:
                session.close()
            self.task_data[task_id] = {"files": file_list, "config": request.model_dump() if hasattr(request, 'model_dump') else None}
            
            p = self.tasks[task_id].progress
            p.total = len(file_list)
            self.tasks[task_id].status = TaskStatus.IDLE
            
            self._save_data()
            
            return self.tasks[task_id]

        except Exception as e:
            self.tasks[task_id].status = TaskStatus.ERROR
            self._save_data()
            raise e

    async def start_task(self, request: StartTaskRequest):
        """开始分类任务 / Start classification task"""
        task_id = str(uuid.uuid4())
        self._init_task(task_id)
        self.tasks[task_id].status = TaskStatus.RUNNING
        
        stop_event = asyncio.Event()
        self._stop_events[task_id] = stop_event

        # Async Start
        asyncio.create_task(self._process_task(task_id, request, stop_event))
        
        # Initial Save + Config Persistence
        session = SessionLocal()
        try:
             # Ensure model exists via _save_data or manual
             # _init_task created the model. self.tasks[task_id] is in memory.
             # We need to update config.
             tm = session.query(TaskModel).filter(TaskModel.id == task_id).first()
             if not tm:
                 # Should exist, but safety
                 tm = TaskModel(id=task_id, status=TaskStatus.RUNNING.value, start_time=self.tasks[task_id].startTime)
                 session.add(tm)
             
             tm.status = TaskStatus.RUNNING.value
             tm.config = request.model_dump()
             session.commit()
        except Exception as e:
            logger.error(f"Failed to save task config: {e}")
        finally:
            session.close()

        # Cache config in memory
        if task_id not in self.task_data: self.task_data[task_id] = {}
        self.task_data[task_id]["config"] = request.model_dump()

        return self.tasks[task_id]

    def _load_existing_categories(self, base_paths: List[str] = None) -> List[str]:
        """Load existing categories/subcategories from DB for context, filtered by base_paths"""
        session = SessionLocal()
        try:
            query = session.query(
                ImageResultModel.category, 
                ImageResultModel.subcategory
            ).filter(ImageResultModel.category != None)
            
            # Filter by base_paths if provided
            if base_paths:
                from sqlalchemy import or_
                path_filters = []
                for bp in base_paths:
                    # Normalize path
                    bp_norm = bp.replace("\\", "/")
                    if not bp_norm.endswith("/"):
                        bp_norm += "/"
                    path_filters.append(ImageResultModel.image_path.like(f"{bp_norm}%"))
                if path_filters:
                    query = query.filter(or_(*path_filters))
            
            results = query.distinct().all()
            
            cats = set()
            for cat, sub in results:
                if not cat: continue
                # We format as "Category" or "Category/Subcategory"
                if sub:
                    cats.add(f"{cat}/{sub}")
                else:
                    cats.add(cat)
            
            print(f"[DEBUG] Loaded {len(cats)} existing categories from DB context")
            return list(cats)
        except Exception as e:
            print(f"[WARN] Failed to load existing categories: {e}")
            return []
        finally:
            session.close()

    async def _process_task(self, task_id: str, request: StartTaskRequest, stop_event: asyncio.Event):
        """后台处理循环（支持并发） / Background processing loop (Concurrent)"""
        try:
            print(f"[DEBUG] 开始任务 {task_id}, 模式: {request.taskMode}")
            print(f"[DEBUG] 请求路径: {request.paths}")
            
            # === ORGANIZE MODE: Skip scanning, load tagged records, normalize, and organize ===
            if request.taskMode == TaskMode.ORGANIZE:
                print(f"[Phase 2+3] ORGANIZE 模式: 加载已标签文件并进行规范化整理...")
                await self._organize_tagged_files(task_id, request, stop_event)
                return  # Early exit - ORGANIZE mode doesn't scan
            
            # 1. 递归扫描获取所有文件 / Recursively scan to get all files
            files = []
            # 1. 递归扫描获取所有文件 / Recursively scan to get all files
            files = []
            for path in request.paths:
                await self._recursive_scan(
                    request.alist, # Fix: Pass config object
                    path,
                    files,
                    exclude_names=["Albums", "@eaDir", "#recycle"]
                )
            
            # 增量扫描逻辑 / Incremental Scan Logic
            # Local files: use MD5 matching
            # AList files: use path matching (no MD5 available)
            source = getattr(request.alist, 'source', 'alist')
            
            # Auto-detect local source key from paths if any
            if platform.system() == "Windows" and request.paths and any(re.match(r'^[a-zA-Z]:', p) for p in request.paths):
                source = 'local'
            
            if request.settings.skipProcessed:
                session = SessionLocal()
                try:
                    if source == 'local':
                        # Local: Load processed path -> MD5 mapping
                        # We must check if THIS specific file has changed, not just if the content exists elsewhere.
                        results = session.query(ImageResultModel.image_path, ImageResultModel.md5).filter(
                            ImageResultModel.md5.isnot(None),
                            (ImageResultModel.status == 'completed') | (ImageResultModel.status == 'success')
                        ).all()
                        #{path: md5}
                        processed_file_md5s = {r[0]: r[1] for r in results}
                        logger.info(f"Loaded {len(processed_file_md5s)} processed records (Path->MD5) from DB")
                        
                        # Calculate MD5 for scanned files and filter
                        import hashlib
                        pending_files = []
                        skipped_count = 0
                        for f in files:
                            try:
                                with open(f["path"], 'rb') as fp:
                                    file_md5 = hashlib.md5(fp.read()).hexdigest()
                                f["md5"] = file_md5  # Store for later use
                                
                                # Check if path exists AND md5 matches
                                stored_md5 = processed_file_md5s.get(f["path"])
                                if stored_md5 and stored_md5 == file_md5:
                                    skipped_count += 1
                                else:
                                    # New file (no stored md5) OR Modified file (md5 mismatch) -> Process
                                    pending_files.append(f)
                            except Exception as e:
                                print(f"[WARN] Failed to calculate MD5 for {f['path']}: {e}")
                                pending_files.append(f)  # Include on error
                        
                        print(f"[DEBUG] MD5增量扫描: 跳过 {skipped_count} 个未变更文件，剩余 {len(pending_files)}")
                        files = pending_files
                    else:
                        # AList: Use path matching (no MD5)
                        results = session.query(ImageResultModel.image_path).filter(
                            (ImageResultModel.status == 'completed') | (ImageResultModel.status == 'success')
                        ).all()
                        processed_paths = {r[0] for r in results}
                        logger.info(f"Loaded {len(processed_paths)} processed paths from DB")
                        
                        pending_files = [f for f in files if f["path"] not in processed_paths]
                        skipped_count = len(files) - len(pending_files)
                        
                        if files and processed_paths:
                            sample_scan = list(f["path"] for f in files[:3])
                            sample_db = list(processed_paths)[:3]
                            print(f"[DEBUG] Sample scan paths: {sample_scan}")
                            print(f"[DEBUG] Sample DB paths: {sample_db}")
                        
                        if skipped_count > 0:
                            print(f"[DEBUG] 路径增量扫描: 跳过 {skipped_count} 个已处理文件，剩余 {len(pending_files)}")
                        else:
                            print(f"[DEBUG] 路径增量扫描: 没有路径匹配，处理全部 {len(files)} 个文件")
                        
                        files = pending_files
                except Exception as e:
                    logger.error(f"Failed to load processed records: {e}")
                finally:
                    session.close()
            
            total = len(files)
            
            self.tasks[task_id].progress.total = total
            self.tasks[task_id].progress.processed = 0
            self.tasks[task_id].totalBatches = (total + request.settings.batchSize - 1) // request.settings.batchSize if total > 0 else 0
            
            if total == 0:
                print(f"[DEBUG] 没有新文件需要处理，任务完成")
                self.tasks[task_id].status = TaskStatus.COMPLETED
                self._save_data()
                return

            # 2. 并发批量处理 / Concurrent Batch Processing
            batch_size = request.settings.batchSize
            total_batches = (total + batch_size - 1) // batch_size
            
            # Concurrency: always use user's setting (fastMode removed)
            concurrency_limit = request.settings.concurrency if hasattr(request.settings, 'concurrency') and request.settings.concurrency else 3
            
            print(f"[DEBUG] 并发限制: {concurrency_limit}")
            semaphore = asyncio.Semaphore(concurrency_limit)
            
            print(f"[DEBUG] 并发处理: {total} 张图片, {total_batches} 批, 并发数 {concurrency_limit}")
            
            # Shared list to collect categories for cross-batch consistency
            # Auto-inject existing DB categories for incremental tasks (filtered by current paths)
            collected_categories = self._load_existing_categories(request.paths)
            categories_lock = asyncio.Lock()
            
            async def process_batch(batch_idx):
                async def check_lifecycle():
                    if stop_event.is_set(): return False
                    while not self._pause_events[task_id].is_set():
                        self.tasks[task_id].status = TaskStatus.PAUSED
                        self._save_data()
                        await self._pause_events[task_id].wait()
                        self.tasks[task_id].status = TaskStatus.RUNNING
                        if stop_event.is_set(): return False
                    return True

                async with semaphore:
                    if not await check_lifecycle(): return

                    start_idx = batch_idx * batch_size
                    end_idx = min(start_idx + batch_size, total)
                    batch_files = files[start_idx:end_idx]
                    
                    print(f"[DEBUG] 开始处理批次 {batch_idx + 1}")
                    
                    batch_images = []
                    batch_file_info = []
                    created_results_objects = [] # Keep track for organization
                    
                    for i, file_item in enumerate(batch_files):
                        print(f"[DEBUG] Processing file {i+1}/{len(batch_files)}: {file_item['path']}")
                        # User requested to NOT check stop here for performance
                        # if not await check_lifecycle(): return 

                        image_url = None
                        source = getattr(request.alist, 'source', 'alist') 
                        
                        if source == 'local':
                            # Local: Read file, resize to thumbnail, and convert to Base64
                            try:
                                file_path = file_item["path"]
                                if os.path.exists(file_path):
                                    thumb_size = getattr(request.settings, 'thumbSize', 768)
                                    
                                    def read_and_resize_sync():
                                        from PIL import Image
                                        import io
                                        import hashlib
                                        import pillow_avif # Register AVIF
                                        
                                        # Calculate MD5 first (Stream to avoid memory spike)
                                        file_md5 = None
                                        try:
                                            hash_md5 = hashlib.md5()
                                            with open(file_path, "rb") as f:
                                                for chunk in iter(lambda: f.read(4096), b""):
                                                    hash_md5.update(chunk)
                                            file_md5 = hash_md5.hexdigest()
                                        except Exception as e:
                                            print(f"[Warn] MD5 Calc failed for {file_path}: {e}")

                                        img = None
                                        try:
                                            # Try standard Pillow open
                                            img = Image.open(file_path)
                                        except Exception as pil_e:
                                            # Fallback
                                            try:
                                                import imagecodecs
                                                import numpy as np
                                                arr = imagecodecs.imread(file_path)
                                                img = Image.fromarray(arr)
                                            except Exception as codec_e:
                                                print(f"[Thumbnail] Both PIL and imagecodecs failed for {file_path}")
                                                raise pil_e

                                        try:
                                            if img.mode in ('RGBA', 'P', 'LA'):
                                                img = img.convert('RGB')
                                            
                                            max_dim = max(img.size)
                                            if max_dim > thumb_size:
                                                ratio = thumb_size / max_dim
                                                new_size = (int(img.size[0] * ratio), int(img.size[1] * ratio))
                                                img = img.resize(new_size, Image.Resampling.LANCZOS)
                                            
                                            buffer = io.BytesIO()
                                            img.save(buffer, format='WEBP', quality=80)
                                            buffer.seek(0)
                                            b64 = base64.b64encode(buffer.read()).decode('utf-8')
                                            return b64, file_md5
                                        except Exception as e:
                                            if img: img.close()
                                            raise e
                                            
                                    print(f"[DEBUG] Invoking executor for {file_path}")
                                    encoded_string, file_md5 = await asyncio.get_event_loop().run_in_executor(None, read_and_resize_sync)
                                    print(f"[Thumbnail] processed {file_path[:30]}... ({len(encoded_string)} chars)")
                                    image_url = f"data:image/jpeg;base64,{encoded_string}"
                                    # Inject MD5 into file_item for later use
                                    file_item["md5"] = file_md5
                            except Exception as e:
                                print(f"Error reading local file {file_item['path']}: {e}")
                        
                        else:
                            # AList: Get URL
                            thumb_url = file_item.get("thumb")
                            # (Resolve URL logic...)
                            image_url = thumb_url
                            if not image_url:
                                 try:
                                    path_info = await alist_client.get_path(request.alist.server, request.alist.token, file_item["path"])
                                    if path_info["success"]:
                                        image_url = path_info["data"].get("raw_url") or path_info["data"].get("url")
                                 except: pass
                        
                        if image_url:
                            batch_images.append({"url": image_url, "id": str(uuid.uuid4())})
                            batch_file_info.append(file_item)
                    
                    if batch_images:
                        custom_prompt = request.settings.customPrompt if hasattr(request.settings, 'customPrompt') else None
                        subcategory_depth = request.settings.subcategoryDepth if hasattr(request.settings, 'subcategoryDepth') else 1
                        language = request.settings.language if hasattr(request.settings, 'language') else "Chinese"
                        print(f"[DEBUG] AI分类层级: {subcategory_depth}, 语言: {language}, 自定义Prompt: {'Yes' if custom_prompt else 'No'}, 已有分类: {len(collected_categories)}")
                        
                        # Retry logic for failed batches
                        max_retries = 2
                        ai_results = None
                        for attempt in range(max_retries + 1):
                            if not await check_lifecycle(): return
                            try:
                                # Pass collected categories for naming consistency
                                ai_results = await ai_client.classify_images_batch(
                                    request.model, batch_images, custom_prompt, 
                                    subcategory_depth, language, collected_categories,
                                    thumb_size=request.settings.thumbSize
                                )
                                # Check if all results are errors
                                if ai_results and all("error" in r for r in ai_results):
                                    if attempt < max_retries:
                                        print(f"[DEBUG] 批次全部失败，重试 ({attempt + 1}/{max_retries})...")
                                        await asyncio.sleep(2)  # Brief delay before retry
                                        continue
                                break
                            except Exception as e:
                                print(f"[DEBUG] 批次请求异常: {e}")
                                if attempt < max_retries:
                                    print(f"[DEBUG] 重试 ({attempt + 1}/{max_retries})...")
                                    await asyncio.sleep(2)
                                else:
                                    ai_results = [{"error": str(e)} for _ in batch_images]
                        
                        if ai_results is None:
                            ai_results = [{"error": "No response after retries"} for _ in batch_images]
                        
                        # Save results (Using ID matching for robustness)
                        # 1. Map ID -> File Info
                        id_to_file = {}
                        for idx, img_req in enumerate(batch_images):
                             id_to_file[img_req["id"]] = batch_file_info[idx]
                        # Map ID -> Thumb URL (Base64)
                        id_to_thumb = {img["id"]: img["url"] for img in batch_images}
                            
                        processed_ids = set()
                        
                        for ai_result in ai_results:
                            res_id = ai_result.get("id")
                            if not res_id:
                                print(f"[WARN] AI result missing ID: {ai_result}")
                                continue
                                
                            file_info = id_to_file.get(res_id)
                            if not file_info:
                                print(f"[WARN] AI returned ID {res_id} not in batch IDs")
                                continue
                                    
                            processed_ids.add(res_id)
                                
                            if "error" in ai_result:
                                 print(f"[DEBUG] 图片分类失败: {file_info['path'][:50]}... 错误: {ai_result.get('error', 'Unknown')[:100]}")
                                 self.tasks[task_id].progress.failed += 1
                                 continue
                                    
                            classification = ClassificationResult(
                                category=ai_result.get("category", "Unknown"),
                                subcategory=ai_result.get("subcategory"),
                                tags=ai_result.get("tags", []),
                                description=ai_result.get("description"),
                                # Use 'nsfw' from AI (new), fall back to 'confidence' (old) for compatibility
                                confidence=ai_result.get("nsfw", ai_result.get("confidence", 0.0))
                            )
                            res_obj = ImageResult(
                                id=str(uuid.uuid4()),
                                imagePath=file_info["path"],
                                thumbUrl=id_to_thumb.get(res_id, ""), # Use captured thumb
                                classification=classification,
                                status="labeled", # Intermediate status
                                processedAt=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                                size=file_info.get("size", 0),
                                md5=file_info.get("md5")
                            )
                            # Save to DB directly
                            self._add_result_db(task_id, res_obj)
                            created_results_objects.append(res_obj)
                            
                            # Collect category path for cross-batch consistency
                            cat_path = classification.category
                            if classification.subcategory:
                                cat_path = f"{classification.category}/{classification.subcategory}"
                            async with categories_lock:
                                if cat_path not in collected_categories:
                                    collected_categories.append(cat_path)
                            
                            self.tasks[task_id].progress.successful += 1
                            self.tasks[task_id].progress.processed += 1
                    
                    
                    if batch_images:
                        # Check for files that were not processed (missing ID in AI response)
                        for req_id, file_item in id_to_file.items():
                            if req_id not in processed_ids:
                                print(f"[WARN] 文件未收到AI结果 (ID: {req_id}): {file_item['path']}")
                                self.tasks[task_id].progress.failed += 1


                    # Update current batch for UI
                    self.tasks[task_id].currentBatch = max(self.tasks[task_id].currentBatch or 0, batch_idx + 1)
                    
                    # 3. 如果开启整理且为 ORGANIZE 模式，整理这批文件
                    # FULL 模式：等规范化后再整理
                    # TAG_ONLY 模式：只打标签，不移动
                    if request.settings.outputAlbums and request.taskMode == TaskMode.ORGANIZE:
                         try:
                             # 此时 DB 中已保存了 "labeled" 的记录
                             await self._organize_batch_atomic(request, task_id, created_results_objects)
                         except Exception as org_e:
                             print(f"[DEBUG] 批次整理失败: {org_e}")
                             # Don't fail the task, just log.
                    
                    # Update status based on task mode
                    # TAG_ONLY: status = 'tagged' (等待后续规范化)
                    # FULL/ORGANIZE with outputAlbums OFF: status = 'completed'
                    if not request.settings.outputAlbums or request.taskMode == TaskMode.TAG_ONLY:
                        # For TAG_ONLY, use 'tagged' status; otherwise 'completed'
                        final_status = "tagged" if request.taskMode == TaskMode.TAG_ONLY else "completed"
                        session = SessionLocal()
                        try:
                            for res_obj in created_results_objects:
                                 db_res = session.query(ImageResultModel).filter(ImageResultModel.id == res_obj.id).first()
                                 if db_res:
                                     db_res.status = final_status
                            session.commit()
                            if request.taskMode == TaskMode.TAG_ONLY:
                                print(f"[Phase 1] 批次 {batch_idx + 1} 标签完成，状态设为 'tagged'")
                        except Exception as e:
                            logger.error(f"Failed to update batch status: {e}")
                        finally:
                            session.close()



            # Create and await tasks
            tasks = [asyncio.create_task(process_batch(i)) for i in range(total_batches)]
            await asyncio.gather(*tasks)
            
            # Update final progress
            if self.tasks[task_id].progress.total > 0:
                self.tasks[task_id].progress.percentage = round(
                    (self.tasks[task_id].progress.processed / self.tasks[task_id].progress.total) * 100, 2
                )
            self._save_data()
            
            # === FULL 模式也执行规范化 ===
            # 在所有批次处理完后，对已标签的分类进行统一规范化，避免冗余文件夹
            if request.taskMode == TaskMode.FULL and not stop_event.is_set():
                print(f"[Full Mode] 开始执行分类规范化...")
                try:
                    from services.category_normalizer import category_normalizer
                    
                    # 加载本次任务处理路径范围内的记录
                    session = SessionLocal()
                    try:
                        # 构建路径前缀查询条件（只处理当前任务路径范围内的图片）
                        from sqlalchemy import or_
                        path_conditions = []
                        for p in request.paths:
                            norm_p = p.replace('\\', '/')
                            path_conditions.append(ImageResultModel.image_path.like(f"{norm_p}%"))
                        
                        # 获取本次任务处理路径范围内的唯一分类
                        base_query = session.query(
                            ImageResultModel.category,
                            ImageResultModel.subcategory
                        ).filter(
                            ImageResultModel.status.in_(['labeled', 'completed']),
                            or_(*path_conditions) if path_conditions else True
                        ).distinct()
                        
                        results = base_query.all()
                        
                        raw_categories = set()
                        for cat, subcat in results:
                            if cat:
                                path = cat
                                if subcat:
                                    path = f"{cat}/{subcat}"
                                raw_categories.add(path)
                        
                        if raw_categories:
                            print(f"[Full Mode] 发现 {len(raw_categories)} 个唯一分类（仅当前路径范围），开始规范化...")
                            
                            model_config_dict = {
                                "baseUrl": request.model.baseUrl,
                                "apiKey": request.model.apiKey,
                                "modelName": request.model.modelName
                            }
                            
                            category_mapping = await category_normalizer.normalize(
                                list(raw_categories),
                                model_config_dict,
                                batch_size=request.settings.normBatchSize
                            )
                            
                            # 更新仅限当前路径范围内的记录
                            updated_count = 0
                            records_query = session.query(ImageResultModel).filter(
                                ImageResultModel.status.in_(['labeled', 'completed']),
                                or_(*path_conditions) if path_conditions else True
                            )
                            
                            for rec in records_query.all():
                                if rec.category:
                                    orig_path = rec.category
                                    if rec.subcategory:
                                        orig_path = f"{rec.category}/{rec.subcategory}"
                                    
                                    new_path = category_mapping.get(orig_path, orig_path)
                                    
                                    if new_path != orig_path:
                                        parts = new_path.split("/", 1)
                                        rec.category = parts[0]
                                        rec.subcategory = parts[1] if len(parts) > 1 else None
                                        updated_count += 1
                            
                            session.commit()
                            print(f"[Full Mode] 规范化完成，更新了 {updated_count} 条记录")
                            
                            # === Full Mode: 规范化后整理文件 ===
                            if request.settings.outputAlbums and not stop_event.is_set():
                                print(f"[Full Mode] 开始整理已标记的文件...")
                                
                                # Re-query normalized records
                                records_to_organize = session.query(ImageResultModel).filter(
                                    ImageResultModel.status == 'labeled',
                                    or_(*path_conditions) if path_conditions else True
                                ).all()
                                
                                if records_to_organize:
                                    total_to_org = len(records_to_organize)
                                    print(f"[Full Mode] 共 {total_to_org} 个文件待整理")
                                    
                                    batch_size = request.settings.batchSize or 32
                                    for i in range(0, total_to_org, batch_size):
                                        if stop_event.is_set():
                                            print(f"[Full Mode] 整理被停止")
                                            break
                                        
                                        batch_recs = records_to_organize[i:i + batch_size]
                                        batch_results = []
                                        for rec in batch_recs:
                                            classification = ClassificationResult(
                                                category=rec.category or "Unknown",
                                                subcategory=rec.subcategory,
                                                tags=rec.tags or [],
                                                description=rec.description,
                                                confidence=rec.confidence or 0.0
                                            )
                                            result = ImageResult(
                                                id=rec.id,
                                                imagePath=rec.image_path,
                                                thumbUrl=rec.thumb_url or "",
                                                classification=classification,
                                                status="labeled",
                                                processedAt=rec.processed_at,
                                                size=rec.size or 0,
                                                md5=rec.md5
                                            )
                                            batch_results.append(result)
                                        
                                        try:
                                            await self._organize_batch_atomic(request, task_id, batch_results)
                                            print(f"[Full Mode] 整理进度: {min(i + batch_size, total_to_org)}/{total_to_org}")
                                        except Exception as org_e:
                                            print(f"[Full Mode] 批次整理失败: {org_e}")
                                    
                                    print(f"[Full Mode] 文件整理完成")
                    finally:
                        session.close()
                except Exception as norm_e:
                    print(f"[Full Mode] 规范化失败 (非致命): {norm_e}")

            if not stop_event.is_set():
                self.tasks[task_id].status = TaskStatus.COMPLETED
            
            # 清理
            self._save_data()
            if task_id in self._stop_events:
                del self._stop_events[task_id]
            if task_id in self._pause_events:
                del self._pause_events[task_id]

        except Exception as e:
            print(f"处理任务失败 / Failed to process task: {e}")
            import traceback
            traceback.print_exc()
            self.tasks[task_id].status = TaskStatus.ERROR
            self.tasks[task_id].error = str(e)
            self._save_data()

    async def _organize_tagged_files(self, task_id: str, request: StartTaskRequest, stop_event: asyncio.Event):
        """
        Phase 2+3: Organize files that have been tagged but not moved.
        1. Load all 'tagged' status records from DB (filtered by request.paths if provided)
        2. Collect unique category paths
        3. Call CategoryNormalizer to merge/normalize categories
        4. Update DB records with normalized categories
        5. Call _organize_batch_atomic to move files
        """
        from services.category_normalizer import category_normalizer
        
        session = SessionLocal()
        try:
            # 1. Load tagged records
            query = session.query(ImageResultModel).filter(ImageResultModel.status == "tagged")
            
            # Filter by base paths if provided
            if request.paths:
                path_filters = [ImageResultModel.image_path.like(f"{p}%") for p in request.paths]
                query = query.filter(or_(*path_filters))
            
            tagged_records = query.all()
            total = len(tagged_records)
            
            if total == 0:
                print(f"[Phase 2+3] 没有找到待整理的已标签文件")
                self.tasks[task_id].status = TaskStatus.COMPLETED
                self._save_data()
                return
            
            print(f"[Phase 2+3] 加载了 {total} 条待整理记录")
            self.tasks[task_id].progress.total = total
            self._save_data()
            
            # 2. Collect unique category paths
            raw_categories = set()
            for rec in tagged_records:
                if rec.category:
                    path = rec.category
                    if rec.subcategory:
                        path = f"{rec.category}/{rec.subcategory}"
                    raw_categories.add(path)
            
            print(f"[Phase 2+3] 发现 {len(raw_categories)} 个唯一分类路径，开始规范化...")
            
            # 3. Normalize categories via AI
            model_config_dict = {
                "baseUrl": request.model.baseUrl,
                "apiKey": request.model.apiKey,
                "modelName": request.model.modelName
            }
            
            category_mapping = await category_normalizer.normalize(
                list(raw_categories),
                model_config_dict
            )
            
            print(f"[Phase 2+3] 规范化完成. {category_normalizer.get_last_merged_summary()}")
            
            # 4. Update DB records with normalized categories
            updated_count = 0
            for rec in tagged_records:
                if stop_event.is_set():
                    print(f"[Phase 2+3] 任务被停止")
                    break
                
                if rec.category:
                    # Build original path
                    orig_path = rec.category
                    if rec.subcategory:
                        orig_path = f"{rec.category}/{rec.subcategory}"
                    
                    # Get normalized path
                    new_path = category_mapping.get(orig_path, orig_path)
                    
                    if new_path != orig_path:
                        # Parse new path into category/subcategory
                        parts = new_path.split("/", 1)
                        rec.category = parts[0]
                        rec.subcategory = parts[1] if len(parts) > 1 else None
                        updated_count += 1
            
            session.commit()
            print(f"[Phase 2+3] 更新了 {updated_count} 条记录的分类路径")
            
            # 5. Organize files in batches
            batch_size = request.settings.batchSize or 32
            for i in range(0, total, batch_size):
                if stop_event.is_set():
                    print(f"[Phase 2+3] 任务被停止")
                    break
                
                batch_records = tagged_records[i:i + batch_size]
                
                # Convert DB records to ImageResult objects for _organize_batch_atomic
                batch_results = []
                for rec in batch_records:
                    classification = ClassificationResult(
                        category=rec.category or "Unknown",
                        subcategory=rec.subcategory,
                        tags=rec.tags or [],
                        description=rec.description,
                        confidence=rec.confidence or 0.0
                    )
                    result = ImageResult(
                        id=rec.id,
                        imagePath=rec.image_path,
                        thumbUrl=rec.thumb_url or "",
                        classification=classification,
                        status="tagged",
                        processedAt=rec.processed_at,
                        size=rec.size or 0,
                        md5=rec.md5
                    )
                    batch_results.append(result)
                
                try:
                    await self._organize_batch_atomic(request, task_id, batch_results)
                    self.tasks[task_id].progress.processed += len(batch_records)
                    self.tasks[task_id].progress.successful += len(batch_records)
                except Exception as org_e:
                    print(f"[Phase 2+3] 批次整理失败: {org_e}")
                    self.tasks[task_id].progress.failed += len(batch_records)
                
                # Update progress percentage
                self.tasks[task_id].progress.percentage = round(
                    (self.tasks[task_id].progress.processed / total) * 100, 2
                )
                self._save_data()
            
            # Complete
            if not stop_event.is_set():
                self.tasks[task_id].status = TaskStatus.COMPLETED
            self._save_data()
            print(f"[Phase 2+3] ORGANIZE 模式完成")
            
        except Exception as e:
            print(f"[Phase 2+3] 规范化整理失败: {e}")
            import traceback
            traceback.print_exc()
            self.tasks[task_id].status = TaskStatus.ERROR
            self.tasks[task_id].error = str(e)
            self._save_data()
        finally:
            session.close()

    async def _organize_batch_atomic(self, request: StartTaskRequest, task_id: str, results: List[ImageResult]):
        """Atomic organization of a batch of files (Local + AList + README)"""
        if not results: return

        # 1. Determine Albums Root
        if len(request.paths) == 1:
            albums_root = f"{request.paths[0].rstrip('/')}/Albums"
        else:
            albums_root = request.settings.albumsRoot.rstrip('/')
        
        # 2. Group files by classification logic (Category/Subcategory)
        folder_files = {} # folder_path -> list of (src_dir, filename, result)
        
        for result in results:
            if result.classification:
                classification = result.classification
                category = classification.category or "Uncategorized"
                subcategory = classification.subcategory
                
                # Enforce subcategory depth
                if subcategory:
                    depth = request.settings.subcategoryDepth or 1
                    parts = subcategory.replace('\\', '/').split('/')
                    if len(parts) > depth:
                        subcategory = '/'.join(parts[:depth])
                
                if subcategory:
                    folder_path = f"{category}/{subcategory}"
                else:
                    folder_path = category
                
                image_path = result.imagePath
                parts = image_path.rsplit('/', 1)
                if len(parts) == 2:
                    src_dir, filename = parts
                else:
                    src_dir = "/"
                    filename = parts[0]
                
                if folder_path not in folder_files:
                    folder_files[folder_path] = []
                folder_files[folder_path].append((src_dir, filename, result))

        source = getattr(request.alist, 'source', 'alist')
        
        # Auto-detect local path (Windows Drive Letter)
        if platform.system() == "Windows" and request.paths and any(re.match(r'^[a-zA-Z]:', p) for p in request.paths):
            source = 'local'
        
        def sanitize_path(path: str) -> str:
            invalid_chars = '<>:"|?*'
            for char in invalid_chars:
                path = path.replace(char, '_')
            return path
            
        session = SessionLocal()
        try:
            # 3. Process Organization
            for folder_path, files in folder_files.items():
                safe_folder_path = sanitize_path(folder_path)
                full_path = f"{albums_root}/{safe_folder_path}"
                
                if source == 'local':
                    # --- Local Logic ---
                    try:
                        os.makedirs(full_path, exist_ok=True)
                    except Exception as e:
                        print(f"[DEBUG] [Local] Create dir failed: {e}")
                        continue
                        
                    if task_id in self._stop_events and self._stop_events[task_id].is_set():
                        break
                        
                    for src_dir, filename, original_result in files:
                        # Check stop event for each file
                        if task_id in self._stop_events and self._stop_events[task_id].is_set():
                            print(f"[Local] Task stopped, halting file operations")
                            break
                            
                        src_file = os.path.join(src_dir, filename)
                        base_name, ext = os.path.splitext(filename)
                        dst_file = os.path.join(full_path, filename)
                        counter = 1
                        while os.path.exists(dst_file):
                            new_filename = f"{base_name}_{counter}{ext}"
                            dst_file = os.path.join(full_path, new_filename)
                            counter += 1
                        
                        try:
                            # Synchronous copy/move in thread pool
                            use_move = request.settings.moveMode == 'move'
                            print(f"[Local] {'Moving' if use_move else 'Copying'}: {src_file} -> {dst_file}")
                            
                            if not os.path.exists(src_file):
                                print(f"[Local] ERROR: Source file not found: {src_file}")
                                continue
                                
                            def file_op_sync():
                                if use_move:
                                    shutil.move(src_file, dst_file)
                                else:
                                    shutil.copy2(src_file, dst_file)
                            await asyncio.get_event_loop().run_in_executor(None, file_op_sync)
                            print(f"[Local] SUCCESS: {'Moved' if use_move else 'Copied'} {filename}")
                            
                            # Add NEW result (Completed)
                            new_result = ImageResultModel(
                                id=str(uuid.uuid4()),
                                task_id=task_id,
                                image_path=dst_file.replace('\\', '/'),
                                thumb_url=original_result.thumbUrl,
                                status="completed", 
                                processed_at=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                                category=original_result.classification.category,
                                subcategory=original_result.classification.subcategory,
                                tags=original_result.classification.tags,
                                description=original_result.classification.description,
                                confidence=original_result.classification.confidence,
                                size=original_result.size
                            )
                            session.add(new_result)

                            # Update ORIGINAL result status
                            db_orig = session.query(ImageResultModel).filter(ImageResultModel.id == original_result.id).first()
                            if db_orig:
                                db_orig.status = "completed"
                                
                        except Exception as e:
                            print(f"[DEBUG] [Local] Copy failed {filename}: {e}")

                else:
                    # --- AList Logic ---
                    print(f"[DEBUG] [AList] Creating dir: {full_path}")
                    mkdir_res = await alist_client.mkdir(request.alist.server, request.alist.token, full_path)
                    if not mkdir_res["success"]:
                        print(f"[DEBUG] Mkdir failed: {mkdir_res.get('error')}")
                        continue
                    
                    if task_id in self._stop_events and self._stop_events[task_id].is_set():
                        break
                        
                    # Group by src_dir for batch copy
                    src_groups = {} # src_dir -> [filenames]
                    file_map = {}   # (src_dir, filename) -> original_result
                    
                    for src_dir, filename, result in files:
                        if src_dir not in src_groups: src_groups[src_dir] = []
                        src_groups[src_dir].append(filename)
                        file_map[(src_dir, filename)] = result
                    
                    # Concurrency for AList copy
                    copy_limit = request.settings.copyConcurrency if hasattr(request.settings, 'copyConcurrency') and request.settings.copyConcurrency else 5
                    copy_sem = asyncio.Semaphore(copy_limit)
                    copy_tasks = []
                    
                    async def copy_batch_wrapper(s_dir, f_names):
                        async with copy_sem:
                            if task_id in self._stop_events and self._stop_events[task_id].is_set():
                                return (False, s_dir, [])
                            
                            print(f"[DEBUG] AList Copying {len(f_names)} files from {s_dir}")
                            res = await alist_client.copy(
                                request.alist.server, request.alist.token,
                                s_dir, full_path, f_names
                            )
                            if res["success"]:
                                return (True, s_dir, f_names)
                            else:
                                print(f"[DEBUG] Copy batch failed: {res.get('error')}")
                                return (False, s_dir, [])

                    for s_dir, f_names in src_groups.items():
                        copy_tasks.append(asyncio.create_task(copy_batch_wrapper(s_dir, f_names)))
                    
                    if copy_tasks:
                        results_batch = await asyncio.gather(*copy_tasks)
                        
                        # Process results to update DB
                        for success, s_dir, copied_names in results_batch:
                            if success:
                                for fname in copied_names:
                                    orig = file_map.get((s_dir, fname))
                                    if not orig: continue
                                    
                                    # Create new result
                                    # For AList, destination path is full_path/fname
                                    # We don't have exact full path from AList response, assuming it matches
                                    dst_path_alist = f"{full_path}/{fname}"
                                    
                                    new_result = ImageResultModel(
                                        id=str(uuid.uuid4()),
                                        task_id=task_id,
                                        image_path=dst_path_alist, # AList path
                                        thumb_url=orig.thumbUrl,
                                        status="completed",
                                        processed_at=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                                        category=orig.classification.category,
                                        subcategory=orig.classification.subcategory,
                                        tags=orig.classification.tags,
                                        description=orig.classification.description,
                                        confidence=orig.classification.confidence,
                                        size=orig.size
                                    )
                                    session.add(new_result)
                                    
                                    # Update ORIGINAL
                                    db_orig = session.query(ImageResultModel).filter(ImageResultModel.id == orig.id).first()
                                    if db_orig:
                                        db_orig.status = "completed"

            session.commit()
            
            # Check if task was stopped before writing additional files
            stop_event = self._stop_events.get(task_id)
            if stop_event and stop_event.is_set():
                print(f"[DEBUG] Task stopped, skipping readme/sidecar generation")
                return
            
            # 4. README Generation (Buffered)
            print(f"[DEBUG] Checking readme: generateReadme={getattr(request.settings, 'generateReadme', 'N/A')}, source={source}")
            if hasattr(request.settings, 'generateReadme') and request.settings.generateReadme:
                print(f"[DEBUG] Generating readme for {len(results)} results, source={source}")
                if source == 'local':
                    # Local mode readme generation
                    await self._update_readmes_local(request, task_id, results, albums_root)
                else:
                    await self._update_readmes(request, task_id, results, albums_root)
            
            # Check again before sidecar
            if stop_event and stop_event.is_set():
                print(f"[DEBUG] Task stopped, skipping sidecar generation")
                return
            
            # 5. Sidecar Metadata Generation
            print(f"[DEBUG] Checking sidecar: outputSidecar={getattr(request.settings, 'outputSidecar', 'N/A')}")
            if hasattr(request.settings, 'outputSidecar') and request.settings.outputSidecar:
                print(f"[DEBUG] Generating sidecar for {len(results)} results, source={source}")
                await self._generate_sidecar_metadata(request, task_id, results, albums_root, source)
                
        except Exception as e:
            logger.error(f"Failed to organize atomic batch: {e}")
            session.rollback()
        finally:
            session.close()

    async def _update_readmes(self, request, task_id, results, albums_root):
        """Helper to update README.md for AList albums"""
        from routers.alist import alist_client
        
        batch_readme_updates = {} # folder -> list of new entries
        print(f"[README] Processing {len(results)} results for AList readme")
        
        processed_count = 0
        for result in results:
            print(f"[README] Result status: {result.status}, has classification: {result.classification is not None}")
            if result.status not in ("completed", "labeled"):
                continue
            
            classification = result.classification
            if not classification:
                continue
                
            category = classification.category or "Uncategorized"
            subcategory = classification.subcategory
            
            # Target dir
            target_dir = f"{albums_root}/{category}"
            if subcategory:
                target_dir = f"{target_dir}/{subcategory}"
            
            full_path = target_dir
            
            # Generate content
            if result.imagePath:
                filename = result.imagePath.split('/')[-1]
            else:
                filename = result.id
            
            category_text = category
            subcategory_text = subcategory if subcategory else ""
            
            tags_list = classification.tags or []
            tags_html = ' '.join([f"`{t}`" for t in tags_list])
            
            desc_text = classification.description or ""
            desc_attr = desc_text.replace('"', '&quot;')
            
            conf_val = classification.confidence or 0.0
            conf_tag = f"`Confidence: {conf_val:.2f}`"

            entry = f"### {filename}\n"
            entry += f'<img src="{filename}" alt="{filename}" title="{desc_attr}" width="200" style="max-width: 100%; border-radius: 8px;" />\n\n'
            entry += f"**Tags**: {tags_html} {conf_tag}\n"
            entry += f"\n*Category: {category_text}/{subcategory_text}*\n"
            entry += "\n---\n\n"

            if full_path not in batch_readme_updates:
                batch_readme_updates[full_path] = []
            batch_readme_updates[full_path].append((filename, entry))

        # Flush updates
        import re
        for folder_path, entries in batch_readme_updates.items():
            if task_id not in self.readme_buffers:
                self.readme_buffers[task_id] = {}
            
            # Load existing
            if folder_path not in self.readme_buffers[task_id]:
                existing_content = await alist_client.get_text(
                    request.alist.server,
                    request.alist.token,
                    f"{folder_path}/readme.md"
                )
                if existing_content:
                    self.readme_buffers[task_id][folder_path] = existing_content
                    if not self.readme_buffers[task_id][folder_path].endswith("\n"):
                        self.readme_buffers[task_id][folder_path] += "\n"
                    if not self.readme_buffers[task_id][folder_path].strip().endswith("---"):
                        self.readme_buffers[task_id][folder_path] += "\n---\n\n"
                else:
                    self.readme_buffers[task_id][folder_path] = f"# Album: {folder_path.split('/')[-1]}\n\n"
            
            # Update/Append
            for fname, entry_content in entries:
                # Regex match ### fname ... ---
                existing_text = self.readme_buffers[task_id][folder_path]
                # Note: This regex is simplified.
                pattern = re.compile(f"### {re.escape(fname)}.*?(?=\\n---|\\Z)", re.DOTALL)
                
                replace_pattern = re.compile(f"### {re.escape(fname)}.*?\\n---\\n\\n", re.DOTALL)
                
                if replace_pattern.search(existing_text):
                     self.readme_buffers[task_id][folder_path] = replace_pattern.sub(entry_content, existing_text)
                else:
                     # Append
                     self.readme_buffers[task_id][folder_path] += entry_content
            
            # Write back
            # print(f"[DEBUG] Updating README: {folder_path}")
            await alist_client.put_text(
                request.alist.server,
                request.alist.token,
                f"{folder_path}/readme.md",
                self.readme_buffers[task_id][folder_path]
            )

    async def _update_readmes_local(self, request, task_id, results, albums_root):
        """Helper to generate README.md for local albums"""
        batch_readme_updates = {}  # folder -> list of entries
        
        for result in results:
            if result.status != "completed":
                continue
            
            classification = result.classification
            if not classification:
                continue
                
            category = classification.category or "Uncategorized"
            subcategory = classification.subcategory
            
            # Target dir
            target_dir = os.path.join(albums_root, category)
            if subcategory:
                target_dir = os.path.join(target_dir, subcategory)
            
            if result.imagePath:
                filename = os.path.basename(result.imagePath)
            else:
                filename = result.id
            
            tags_list = classification.tags or []
            tags_md = ' '.join([f"`{t}`" for t in tags_list])
            
            desc_text = classification.description or ""
            conf_val = classification.confidence or 0.0
            
            entry = f"### {filename}\n"
            entry += f"![{filename}]({filename})\n\n"
            entry += f"**Tags**: {tags_md}\n"
            entry += f"**Confidence**: {conf_val:.2f}\n"
            if desc_text:
                entry += f"\n*{desc_text}*\n"
            entry += "\n---\n\n"
            
            if target_dir not in batch_readme_updates:
                batch_readme_updates[target_dir] = []
            batch_readme_updates[target_dir].append(entry)
        
        # Write to files
        for folder_path, entries in batch_readme_updates.items():
            readme_path = os.path.join(folder_path, "readme.md")
            try:
                # Read existing or create new
                existing_content = ""
                if os.path.exists(readme_path):
                    with open(readme_path, 'r', encoding='utf-8') as f:
                        existing_content = f.read()
                
                if not existing_content:
                    folder_name = os.path.basename(folder_path)
                    existing_content = f"# {folder_name}\n\n"
                
                # Append new entries (avoiding duplicates by filename)
                for entry in entries:
                    filename_line = entry.split('\n')[0]
                    if filename_line not in existing_content:
                        existing_content += entry
                
                with open(readme_path, 'w', encoding='utf-8') as f:
                    f.write(existing_content)
                    
            except Exception as e:
                print(f"[README] Failed to write {readme_path}: {e}")

    async def _generate_sidecar_metadata(self, request, task_id, results, albums_root, source):
        """Generate a single combined metadata.json file in albums_root"""
        import json
        import time
        from routers.alist import alist_client
        
        print(f"[Sidecar] Processing {len(results)} results for combined metadata")
        
        # Build combined metadata structure
        all_metadata = []
        for result in results:
            if result.status not in ("completed", "labeled"):
                continue
            
            classification = result.classification
            if not classification:
                continue
            
            category = classification.category or "Uncategorized"
            subcategory = classification.subcategory
            
            if result.imagePath:
                filename = os.path.basename(result.imagePath) if source == 'local' else result.imagePath.split('/')[-1]
                original_path = result.imagePath
            else:
                filename = result.id
                original_path = result.id
            
            # Determine destination path
            if subcategory:
                dest_path = f"{albums_root}/{category}/{subcategory}/{filename}"
            else:
                dest_path = f"{albums_root}/{category}/{filename}"
            
            metadata = {
                "filename": filename,
                "original_path": original_path,
                "dest_path": dest_path,
                "category": category,
                "subcategory": subcategory,
                "tags": classification.tags or [],
                "description": classification.description or "",
                "confidence": classification.confidence or 0.0,
                "nsfw_score": classification.nsfwScore if hasattr(classification, 'nsfwScore') else None
            }
            all_metadata.append(metadata)
        
        if not all_metadata:
            print("[Sidecar] No results to write")
            return
        
        # Create combined JSON
        combined_data = {
            "generated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
            "total_images": len(all_metadata),
            "albums_root": albums_root,
            "images": all_metadata
        }
        
        json_content = json.dumps(combined_data, ensure_ascii=False, indent=2)
        
        if source == 'local':
            # Local file write
            sidecar_path = os.path.join(albums_root, "metadata.json")
            try:
                os.makedirs(albums_root, exist_ok=True)
                with open(sidecar_path, 'w', encoding='utf-8') as f:
                    f.write(json_content)
                print(f"[Sidecar] Written combined metadata to {sidecar_path}")
            except Exception as e:
                print(f"[Sidecar] Failed to write {sidecar_path}: {e}")
        else:
            # AList write via API
            try:
                sidecar_path = f"{albums_root}/metadata.json"
                await alist_client.put_text(
                    request.alist.server,
                    request.alist.token,
                    sidecar_path,
                    json_content
                )
                print(f"[Sidecar] Written combined metadata to {sidecar_path}")
            except Exception as e:
                print(f"[Sidecar] Failed to write {sidecar_path}: {e}")

    def get_task_status(self, task_id: str):
        return self.tasks.get(task_id)

    def stop_task(self, task_id: str):
        if task_id in self._stop_events:
            self._stop_events[task_id].set()
        
        # 强制更新状态
        if task_id in self.tasks:
            self.tasks[task_id].status = TaskStatus.IDLE
            self._save_data()

    def pause_task(self, task_id: str):
        if task_id in self._pause_events:
            self._pause_events[task_id].clear()
            if task_id in self.tasks:
                self.tasks[task_id].status = TaskStatus.PAUSED
                self._save_data()
            
    def resume_task(self, task_id: str):
        print(f"[DEBUG] Resuming task {task_id}")
        
        # 1. Normal Resume (Paused in Memory)
        if task_id in self._pause_events and not self._pause_events[task_id].is_set():
            # Check if stop event is set (zombie check?)
            if task_id in self._stop_events and not self._stop_events[task_id].is_set():
                print(f"[DEBUG] Ensuring pause event is set for {task_id}")
                self._pause_events[task_id].set()
                if task_id in self.tasks:
                    self.tasks[task_id].status = TaskStatus.RUNNING
                    self._save_data()
                return

        # 2. Restart Resume (Service Restarted / Zombie)
        # If task is PAUSED/RUNNING in DB/Memory but NO active thread (event not present or unset loop)
        # We need to detect if logic is running.
        # Simple heuristic: If _stop_events[task_id] is missing, logic is definitely DEAD.
        if task_id not in self._stop_events:
            print(f"[DEBUG] Restoring zombie task {task_id}")
            
            # Load config
            config_data = None
            if task_id in self.task_data and "config" in self.task_data[task_id]:
                config_data = self.task_data[task_id]["config"]
            
            if not config_data:
                # Try load from DB if missing in memory (should happen in _load_data but double check)
                session = SessionLocal()
                try:
                    tm = session.query(TaskModel).filter(TaskModel.id == task_id).first()
                    if tm and tm.config:
                       config_data = tm.config
                finally:
                    session.close()
            
            if config_data:
                try:
                    req = StartTaskRequest(**config_data)
                    # Force update settings for safety?
                    # req.settings.skipProcessed = True # Force incremental check
                    
                    # Re-init events
                    stop_event = asyncio.Event()
                    self._stop_events[task_id] = stop_event
                    self._pause_events[task_id] = asyncio.Event()
                    self._pause_events[task_id].set() # Initially running
                    
                    self.tasks[task_id].status = TaskStatus.RUNNING
                    
                    # Launch
                    asyncio.create_task(self._process_task(task_id, req, stop_event))
                    self._save_data()
                    print(f"[DEBUG] Task {task_id} restarted from persistence.")
                    return
                except Exception as e:
                    print(f"[DEBUG] Failed to reconstruct task request: {e}")
                    self.tasks[task_id].error = f"Resume Failed: {e}"
            else:
                 print(f"[DEBUG] No config found for task {task_id}, cannot resume.")
                 self.tasks[task_id].error = "Cannot resume: Missing configuration"
        
        # Fallback for unexpected states
        if task_id in self._pause_events:
             self._pause_events[task_id].set()


    def get_results(self, task_id: str, page: int = 1, page_size: int = 50):
        """从数据库分页获取结果 / Get paginated results from DB"""
        session = SessionLocal()
        try:
            offset = (page - 1) * page_size
            total = session.query(ImageResultModel).filter(ImageResultModel.task_id == task_id).count()
            db_results = session.query(ImageResultModel).filter(
                ImageResultModel.task_id == task_id
            ).offset(offset).limit(page_size).all()
            
            results_list = [result_to_schema(r) for r in db_results]
            
            return {
                "results": results_list,
                "total": total,
                "page": page,
                "pageSize": page_size
            }
        except Exception as e:
            logger.error(f"Failed to get results: {e}")
            return {"results": [], "total": 0}
        finally:
            session.close()

    def search_images(self, query: str, base_path: Optional[str] = None, page: int = 1, page_size: int = 50, tags: Optional[List[str]] = None):
        """搜索图片 / Search images"""
        session = SessionLocal()
        try:
            from sqlalchemy import or_, and_, cast, String, true, select, desc
            import json
            
            offset = (page - 1) * page_size
            filters = []
            
            # 1. Base Path Filter
            if base_path:
                norm_base = base_path.replace("\\", "/").rstrip("/")
                filters.append(or_(
                    ImageResultModel.image_path == norm_base,
                    ImageResultModel.image_path.like(f"{norm_base}/%")
                ))

            # 2. Text Query Filter
            if query and query.strip():
                terms = query.strip().split()
                for term in terms:
                    term_conditions = [
                        ImageResultModel.image_path.contains(term),
                        ImageResultModel.category.contains(term),
                        ImageResultModel.subcategory.contains(term)
                    ]
                    
                    # Handle Unicode tags search in JSON
                    try:
                        # json.dumps("网页") -> "\"\u7f51\u9875\"" (includes quotes)
                        unicode_term = json.dumps(term, ensure_ascii=True).strip('"')
                        
                        if unicode_term != term:
                            term_conditions.append(cast(ImageResultModel.tags, String).contains(unicode_term))
                    except Exception as e:
                        logger.warning(f"Unicode term processing failed: {e}")

                    # Also match raw tags string just in case
                    term_conditions.append(cast(ImageResultModel.tags, String).contains(term))
                    
                    filters.append(or_(*term_conditions))

            # 3. Tags Filter (AND logic)
            if tags and len(tags) > 0:
                for tag in tags:
                    # For each selected tag, we must have it in the tags JSON
                    # Tags might be stored as Unicode-escaped, so we need to check both forms
                    tag_conditions = []
                    
                    # Try Unicode escaped form (for Chinese characters stored as \uXXXX)
                    try:
                        unicode_tag = json.dumps(tag, ensure_ascii=True).strip('"')
                        if unicode_tag != tag:
                            tag_conditions.append(cast(ImageResultModel.tags, String).contains(unicode_tag))
                    except Exception as e:
                        logger.warning(f"Unicode tag conversion failed: {e}")
                    
                    # Also try raw tag (in case stored as plain text)
                    tag_conditions.append(cast(ImageResultModel.tags, String).contains(tag))
                    
                    # Match if either form is found
                    filters.append(or_(*tag_conditions))

            # Combine all filters with AND
            final_filter = and_(*filters) if filters else true()
            
            # Debug log
            # stmt = select(ImageResultModel).filter(final_filter)
            # compile_stmt = stmt.compile(compile_kwargs={"literal_binds": True})
            # logger.info(f"Search Query: {compile_stmt}")

            total = session.query(ImageResultModel).filter(final_filter).count()
            db_results = session.query(ImageResultModel).filter(final_filter).order_by(
                desc(ImageResultModel.processed_at)
            ).offset(offset).limit(page_size).all()
            
            # Self-Healing: Check if files exist locally
            valid_results = []
            phantom_ids = []
            
            for r in db_results:
                 path = r.image_path
                 # Check if it's a Windows local path (has drive letter at position 1)
                 # AList paths like /E5 2/... should NOT be checked for existence
                 is_windows_local_path = path and len(path) > 2 and path[1] == ':'
                 if is_windows_local_path:
                     if not os.path.exists(path):
                         logger.warning(f"[Self-Healing] Detected phantom file: {path}, marking for deletion.")
                         phantom_ids.append(r.id)
                         continue
                 valid_results.append(result_to_schema(r))
                 
            # Remove phantom entries from DB
            if phantom_ids:
                try:
                    session.query(ImageResultModel).filter(ImageResultModel.id.in_(phantom_ids)).delete(synchronize_session=False)
                    session.commit()
                    # Determine if we should decrease total? 
                    # Yes, technically. But for pagination it might be weird. 
                    # Let's adjust total count to reflect current validity roughly.
                    total -= len(phantom_ids)
                    logger.info(f"[Self-Healing] Removed {len(phantom_ids)} phantom entries.")
                except Exception as e:
                    logger.error(f"[Self-Healing] Failed to delete phantoms: {e}")
                    session.rollback()
            
            return {
                "results": valid_results,
                "total": total,
                "page": page,
                "pageSize": page_size
            }
        except Exception as e:
            logger.error(f"Failed to search images: {e}")
            import traceback
            traceback.print_exc()
            return {"results": [], "total": 0}
        finally:
            session.close()

    def get_all_tasks(self):
        """获取所有任务列表 / Get all tasks"""
        return list(self.tasks.values())

    def get_tags(self, limit: int = 100, base_path: Optional[str] = None, page: int = 1):
        """获取标签统计 / Get tag statistics"""
        session = SessionLocal()
        try:
            # SQLite specific: parse JSON tags
            from sqlalchemy import func, cast, String, and_, true, tuple_
            import os
            
            # Filter condition
            filters = []
            if base_path:
                # Remove trailing slash to avoid double slash in like query (e.g. D://%)
                norm_base = base_path.replace("\\", "/").rstrip("/")
                # print(f"[DEBUG] Filtering tags by path: {norm_base}")
                
                filters.append(or_(
                    ImageResultModel.image_path == norm_base, # Exact match (file?)
                    ImageResultModel.image_path.like(f"{norm_base}/%"),
                ))
            
            final_filter = and_(*filters) if filters else true()

            # Query tags, path, and id
            query = session.query(ImageResultModel.tags, ImageResultModel.image_path, ImageResultModel.id).filter(final_filter)
            rows = query.all()
            
            tag_counts = defaultdict(int)
            phantom_ids = []
            
            for row in rows:
                tags_json = row[0]
                path = row[1]
                row_id = row[2]
                
                # Self-Healing Check - ONLY for Windows local paths (contains drive letter like C:)
                # AList paths like /E5 2/... should NOT be checked
                is_windows_local_path = path and len(path) > 2 and path[1] == ':'
                if is_windows_local_path:
                    if not os.path.exists(path):
                        # Mark as phantom
                        phantom_ids.append(row_id)
                        continue # Skip counting tags for this file

                if not tags_json: continue
                
                if isinstance(tags_json, list):
                    for tag in tags_json:
                        tag_counts[tag] += 1
                elif isinstance(tags_json, str):
                    try:
                        import json
                        tags_list = json.loads(tags_json)
                        if isinstance(tags_list, list):
                            for tag in tags_list:
                                tag_counts[tag] += 1
                    except:
                        pass
            
            # Remove phantoms
            if phantom_ids:
                try:
                    # Delete in chunks if too many?
                    session.query(ImageResultModel).filter(ImageResultModel.id.in_(phantom_ids)).delete(synchronize_session=False)
                    session.commit()
                    print(f"[Self-Healing] get_tags removed {len(phantom_ids)} phantom files from DB.")
                except Exception as e:
                    print(f"[Self-Healing] Failed to remove phantoms in get_tags: {e}")
                    session.rollback()

            # Sort by frequency
            sorted_tags = sorted(tag_counts.items(), key=lambda x: x[1], reverse=True)
            
            # Pagination
            page = page if page > 0 else 1
            start = (page - 1) * limit
            end = start + limit
            
            paginated_tags = sorted_tags[start:end]
            
            return {
                "tags": paginated_tags,
                "total": len(sorted_tags),
                "page": page,
                "limit": limit
            }
            
        except Exception as e:
            logger.error(f"Failed to get tags: {e}")
            import traceback
            traceback.print_exc()
            return []
        finally:
            session.close()

    def get_results_by_paths(self, paths: List[str]) -> dict:
        """
        批量查询路径对应的分类信息
        用于AList模式下加载标签
        Returns: {path: classification_dict, ...}
        """
        session = SessionLocal()
        try:
            # Query all matching records
            results = session.query(ImageResultModel).filter(
                ImageResultModel.image_path.in_(paths)
            ).all()
            
            # Build path -> classification map
            result_map = {}
            for r in results:
                result_map[r.image_path] = {
                    "category": r.category,
                    "subcategory": r.subcategory,
                    "tags": r.tags if r.tags else [],
                    "description": r.description,
                    "confidence": r.confidence,
                    "status": r.status
                }
            
            return result_map
        except Exception as e:
            logger.error(f"Failed to get results by paths: {e}")
            return {}
        finally:
            session.close()

    def delete_results_by_paths(self, paths: List[str]) -> int:
        """
        批量删除路径对应的数据库记录
        用于AList模式下删除后清理数据库
        Returns: count of deleted records
        """
        session = SessionLocal()
        try:
            total_deleted = 0
            for path in paths:
                norm_path = path.replace("\\", "/")
                
                # Check if it's a directory (ends with / or contains files under it)
                # For safety, try both exact match and prefix match
                
                # Exact match first
                count = session.query(ImageResultModel).filter(
                    ImageResultModel.image_path == norm_path
                ).delete(synchronize_session=False)
                
                # If it might be a folder, also delete children
                prefix = norm_path.rstrip('/') + '/'
                count += session.query(ImageResultModel).filter(
                    ImageResultModel.image_path.like(f"{prefix}%")
                ).delete(synchronize_session=False)
                
                total_deleted += count
            
            session.commit()
            logger.info(f"[delete_results_by_paths] Deleted {total_deleted} DB records for {len(paths)} paths")
            return total_deleted
        except Exception as e:
            logger.error(f"Failed to delete results by paths: {e}")
            session.rollback()
            return 0
        finally:
            session.close()

    def clear_all_data(self) -> int:
        """清除所有任务和结果数据 / Clear all tasks and results from DB"""
        session = SessionLocal()
        try:
            # Delete all image results
            result_count = session.query(ImageResultModel).count()
            session.query(ImageResultModel).delete()
            
            # Delete all tasks
            session.query(TaskModel).delete()
            
            session.commit()
            
            # Clear in-memory data
            self.tasks.clear()
            self.results.clear()
            self.task_data.clear()
            self._stop_events.clear()
            
            print(f"[DEBUG] 已清除数据库: {result_count} 条结果记录")
            return result_count
        except Exception as e:
            session.rollback()
            logger.error(f"Failed to clear database: {e}")
            raise e
        finally:
            session.close()

task_manager = TaskManager()
