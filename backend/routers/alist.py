from fastapi import APIRouter
from schemas import AListConfig, ListRequest, GetRequest, TreeRequest
from services.alist import alist_client

router = APIRouter(prefix="/api/alist", tags=["AList"])

@router.post("/test")
async def test_alist_connection(config: AListConfig):
    return await alist_client.test_connection(config)

@router.post("/login")
async def login(config: AListConfig):
    if not config.username or not config.password:
        return {"success": False, "message": "Username and password required"}
    return await alist_client.login(config.server, config.username, config.password)

@router.post("/list")
async def list_directory(request: ListRequest):
    return await alist_client.list_dir(request.server, request.token, request.path, request.refresh)

@router.post("/get")
async def get_file_info(request: GetRequest):
    return await alist_client.get_path(request.server, request.token, request.path)

# 递归树尚未在 service 实现，先占位
# Recursive tree not implemented in service yet, placeholder
@router.post("/tree")
async def get_tree(request: TreeRequest):
     # 简单实现：仅列出当前层级，后续需实现递归
     # Simple implementation: only list current level, need recursion later
    return await alist_client.list_dir(request.server, request.token, request.path)

# --- 文件操作接口 / File Operations ---
from pydantic import BaseModel
from typing import List

class FileOpRequest(BaseModel):
    server: str
    token: str
    src_dir: str
    dst_dir: str = ""
    names: List[str]

@router.post("/copy")
async def copy_files(request: FileOpRequest):
    """复制文件"""
    return await alist_client.copy(request.server, request.token, request.src_dir, request.dst_dir, request.names)

@router.post("/move")
async def move_files(request: FileOpRequest):
    """移动文件"""
    return await alist_client.move(request.server, request.token, request.src_dir, request.dst_dir, request.names)

class DeleteRequest(BaseModel):
    server: str
    token: str
    dir: str
    names: List[str]

@router.post("/delete")
async def delete_files(request: DeleteRequest):
    """删除文件"""
    # AList API: POST /api/fs/remove
    import httpx
    try:
        async with httpx.AsyncClient(timeout=30) as client:
            resp = await client.post(
                f"{request.server.rstrip('/')}/api/fs/remove",
                headers={"Authorization": request.token},
                json={"dir": request.dir, "names": request.names}
            )
            return resp.json()
    except Exception as e:
        return {"code": 500, "message": str(e)}

