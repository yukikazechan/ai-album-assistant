import httpx
from fastapi import HTTPException
from schemas import AListConfig
from config import settings

class AListClient:
    def __init__(self, config: AListConfig = None):
        self.config = config

    async def test_connection(self, config: AListConfig):
        """测试连接 / Test connection"""
        async with httpx.AsyncClient(timeout=settings.ALIST_TIMEOUT) as client:
            try:
                # 尝试访问 /api/public/settings 或 /api/me 来验证
                # Try accessing /api/public/settings or /api/me to verify
                url = f"{config.server.rstrip('/')}/api/public/settings"
                headers = {}
                if config.token:
                    headers["Authorization"] = config.token
                
                response = await client.get(url, headers=headers)
                
                if response.status_code == 200:
                    return {"success": True, "message": "连接成功 / Connection successful"}
                else:
                    # 尝试 /api/me 需要 token / Try /api/me which requires token
                    if config.token:
                         url_me = f"{config.server.rstrip('/')}/api/me"
                         response_me = await client.get(url_me, headers=headers)
                         if response_me.status_code == 200:
                             return {"success": True, "message": "连接成功 / Connection successful"}

                    raise HTTPException(status_code=401, detail="认证失败或无法访问 / Authentication failed or unreachable")
            except httpx.TimeoutException:
                raise HTTPException(status_code=502, detail="连接超时 / Connection timed out")
            except httpx.RequestError as e:
                raise HTTPException(status_code=502, detail=f"连接错误: {str(e)} / Connection error: {str(e)}")

    async def login(self, server: str, username: str, password: str):
        """登录获取Token / Login to get Token"""
        async with httpx.AsyncClient(timeout=settings.ALIST_TIMEOUT) as client:
            try:
                url = f"{server.rstrip('/')}/api/auth/login"
                res = await client.post(url, json={"username": username, "password": password})
                data = res.json()
                if data.get("code") == 200:
                    return {"success": True, "token": data.get("data", {}).get("token")}
                else:
                     raise HTTPException(status_code=401, detail=data.get("message", "登录失败 / Login failed"))
            except Exception as e:
                raise HTTPException(status_code=502, detail=str(e))

    async def list_dir(self, server: str, token: str, path: str, refresh: bool = False):
        """列出目录 / List directory"""
        async with httpx.AsyncClient(timeout=settings.ALIST_TIMEOUT) as client:
            try:
                url = f"{server.rstrip('/')}/api/fs/list"
                headers = {}
                if token:
                    headers["Authorization"] = token
                res = await client.post(url, json={"path": path, "refresh": refresh}, headers=headers)
                data = res.json()
                if data.get("code") == 200:
                    return {"success": True, "data": data.get("data")}
                else:
                     raise HTTPException(status_code=400, detail=data.get("message", "获取目录失败 / Failed to list directory"))
            except Exception as e:
                 raise HTTPException(status_code=502, detail=str(e))
    
    async def get_path(self, server: str, token: str, path: str):
         """获取路径信息 / Get path info"""
         async with httpx.AsyncClient(timeout=settings.ALIST_TIMEOUT) as client:
            try:
                url = f"{server.rstrip('/')}/api/fs/get"
                headers = {}
                if token:
                    headers["Authorization"] = token
                res = await client.post(url, json={"path": path}, headers=headers)
                data = res.json()
                if data.get("code") == 200:
                    return {"success": True, "data": data.get("data")}
                else:
                     raise HTTPException(status_code=400, detail=data.get("message", "获取信息失败 / Failed to get info"))
            except Exception as e:
                 raise HTTPException(status_code=502, detail=str(e))

    async def mkdir(self, server: str, token: str, path: str):
        """创建目录 / Create directory"""
        async with httpx.AsyncClient(timeout=settings.ALIST_TIMEOUT) as client:
            try:
                url = f"{server.rstrip('/')}/api/fs/mkdir"
                headers = {"Authorization": token} if token else {}
                res = await client.post(url, json={"path": path}, headers=headers)
                data = res.json()
                if data.get("code") == 200:
                    return {"success": True, "message": "目录创建成功"}
                else:
                    # 目录已存在也算成功
                    if "exist" in str(data.get("message", "")).lower():
                        return {"success": True, "message": "目录已存在"}
                    return {"success": False, "error": data.get("message")}
            except Exception as e:
                return {"success": False, "error": str(e)}

    async def copy(self, server: str, token: str, src_dir: str, dst_dir: str, names: list):
        """复制文件 / Copy files
        
        Args:
            src_dir: 源目录路径
            dst_dir: 目标目录路径  
            names: 要复制的文件名列表
        """
        async with httpx.AsyncClient(timeout=settings.ALIST_TIMEOUT) as client:
            try:
                url = f"{server.rstrip('/')}/api/fs/copy"
                headers = {"Authorization": token} if token else {}
                res = await client.post(url, json={
                    "src_dir": src_dir,
                    "dst_dir": dst_dir,
                    "names": names
                }, headers=headers)
                data = res.json()
                if data.get("code") == 200:
                    return {"success": True, "message": "复制成功"}
                else:
                    return {"success": False, "error": data.get("message")}
            except Exception as e:
                return {"success": False, "error": str(e)}

    async def move(self, server: str, token: str, src_dir: str, dst_dir: str, names: list):
        """移动文件 / Move files"""
        async with httpx.AsyncClient(timeout=settings.ALIST_TIMEOUT) as client:
            try:
                url = f"{server.rstrip('/')}/api/fs/move"
                headers = {"Authorization": token} if token else {}
                res = await client.post(url, json={
                    "src_dir": src_dir,
                    "dst_dir": dst_dir,
                    "names": names
                }, headers=headers)
                data = res.json()
                if data.get("code") == 200:
                    return {"success": True, "message": "移动成功"}
                else:
                    return {"success": False, "error": data.get("message")}
            except Exception as e:
                return {"success": False, "error": str(e)}

    async def get_text(self, server: str, token: str, path: str):
        """获取文本文件内容 / Get text file content"""
        # 1. 获取文件信息拿到 raw_url / Get raw_url
        try:
            file_info = await self.get_path(server, token, path)
        except HTTPException:
            # File likely doesn't exist
            return None
            
        if not file_info.get("success"):
            return None 
            
        data = file_info.get("data", {})
        raw_url = data.get("raw_url")
        
        if not raw_url:
            return None
            
        # 2. 下载内容 / Download content
        async with httpx.AsyncClient(timeout=settings.ALIST_TIMEOUT) as client:
            try:
                # raw_url 可能包含签名，直接请求即可 / raw_url might contain signature
                res = await client.get(raw_url)
                if res.status_code == 200:
                    return res.text
                return None
            except Exception:
                return None

    async def put_text(self, server: str, token: str, path: str, content: str):
        """写入文本文件 / Write text file"""
        async with httpx.AsyncClient(timeout=settings.ALIST_TIMEOUT) as client:
            try:
                url = f"{server.rstrip('/')}/api/fs/put"
                headers = {"Authorization": token} if token else {}
                # AList /api/fs/put usually takes 'File-Path' header or json?
                # AList v3: PUT /api/fs/put, Headers: File-Path: /path/to/file, ...
                # Actually, AList docs say PUT /api/fs/put is for uploading file stream.
                # Headers: 'File-Path': path (URL encoded), 'As-Task': 'false'
                # Check AList API docs or existing knowledge. AList usually uses PUT with file content as body.
                
                # Encode path header safe
                from urllib.parse import quote
                encoded_path = quote(path)
                
                headers["File-Path"] = encoded_path
                headers["Content-Type"] = "text/plain"
                
                res = await client.put(url, headers=headers, content=content.encode('utf-8'))
                data = res.json()
                if data.get("code") == 200:
                   return {"success": True, "message": "写入成功"}
                else:
                   return {"success": False, "error": data.get("message")}
            except Exception as e:
                return {"success": False, "error": str(e)}

alist_client = AListClient()

