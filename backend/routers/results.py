from fastapi import APIRouter, HTTPException
from services.task_manager import task_manager

router = APIRouter(prefix="/api/results", tags=["Results"])

@router.get("/search")
async def search_images(q: str = "", basePath: str = None, page: int = 1, limit: int = 50, tags: str = None):
    # tags: comma separated string
    tag_list = tags.split(',') if tags else []
    tag_list = [t.strip() for t in tag_list if t.strip()]
    
    # task_manager.search_images arguments: query, base_path, page, page_size, tags
    data = task_manager.search_images(query=q, base_path=basePath, page=page, page_size=limit, tags=tag_list)
    return {"success": True, "data": data}

@router.get("/tags")
async def get_tags(basePath: str = None, page: int = 1, limit: int = 70):
    # Returns { tags: [[tag, count], ...], total: N, ... }
    return task_manager.get_tags(limit=limit, base_path=basePath, page=page)

@router.get("/{taskId}")
async def get_results(taskId: str, page: int = 1, pageSize: int = 50):
    data = task_manager.get_results(taskId, page, pageSize)
    return {"success": True, "data": data}

from pydantic import BaseModel
from typing import List

class BatchPathsRequest(BaseModel):
    paths: List[str]

@router.post("/batch")
async def get_results_by_paths(request: BatchPathsRequest):
    """
    批量查询路径对应的分类信息
    用于AList模式下加载标签
    """
    data = task_manager.get_results_by_paths(request.paths)
    return {"success": True, "data": data}

@router.post("/delete")
async def delete_results_by_paths(request: BatchPathsRequest):
    """
    批量删除路径对应的数据库记录
    用于AList模式下删除后清理数据库
    """
    deleted = task_manager.delete_results_by_paths(request.paths)
    return {"success": True, "deleted": deleted}


