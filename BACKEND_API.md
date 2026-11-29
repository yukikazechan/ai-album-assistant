# 图片分类后端 API 规范

本文档定义了 Python 后端需要实现的 API 接口，用于与前端进行交互。

## 目录

- [概述](#概述)
- [基础配置](#基础配置)
- [API 接口](#api-接口)
  - [AList 代理接口](#alist-代理接口)
  - [分类任务接口](#分类任务接口)
  - [结果管理接口](#结果管理接口)
- [数据结构](#数据结构)
- [错误处理](#错误处理)

---

## 概述

后端服务作为中间层，主要职责：
1. **CORS 代理**：解决前端直接调用 AList API 的跨域问题
2. **AI 分类**：调用 AI 模型对图片进行分类
3. **任务管理**：管理扫描和分类任务的生命周期
4. **结果存储**：保存和管理分类结果

## 基础配置

### 服务器设置

```python
# 推荐使用 FastAPI
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

app = FastAPI(title="Image Classifier Backend")

# 允许前端跨域访问
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],  # 生产环境应限制为具体域名
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)
```

### 环境变量

```bash
# .env
BACKEND_PORT=8000
ALIST_TIMEOUT=30
AI_MODEL_TIMEOUT=60
```

---

## API 接口

### AList 代理接口

#### 1. 测试连接

```http
POST /api/alist/test
Content-Type: application/json

{
  "server": "https://your-alist-server.com",
  "token": "alist-token-xxx"  // 可选，如果需要认证
}
```

**响应：**
```json
{
  "success": true,
  "message": "连接成功"
}
```

#### 2. 登录获取 Token

```http
POST /api/alist/login
Content-Type: application/json

{
  "server": "https://your-alist-server.com",
  "username": "admin",
  "password": "password123"
}
```

**响应：**
```json
{
  "success": true,
  "token": "alist-token-xxx"
}
```

#### 3. 列出目录内容

```http
POST /api/alist/list
Content-Type: application/json

{
  "server": "https://your-alist-server.com",
  "token": "alist-token-xxx",
  "path": "/photos/2024",
  "refresh": false
}
```

**响应：**
```json
{
  "success": true,
  "data": {
    "content": [
      {
        "name": "vacation",
        "size": 0,
        "is_dir": true,
        "modified": "2024-01-15T10:30:00Z",
        "thumb": ""
      },
      {
        "name": "photo001.jpg",
        "size": 2048576,
        "is_dir": false,
        "modified": "2024-01-15T10:30:00Z",
        "thumb": "https://alist-server.com/d/photos/2024/photo001.jpg?sign=xxx"
      }
    ],
    "total": 2
  }
}
```

#### 4. 获取文件/目录信息

```http
POST /api/alist/get
Content-Type: application/json

{
  "server": "https://your-alist-server.com",
  "token": "alist-token-xxx",
  "path": "/photos/2024/photo001.jpg"
}
```

**响应：**
```json
{
  "success": true,
  "data": {
    "name": "photo001.jpg",
    "size": 2048576,
    "is_dir": false,
    "modified": "2024-01-15T10:30:00Z",
    "raw_url": "https://storage.example.com/photos/2024/photo001.jpg",
    "thumb": "https://alist-server.com/d/photos/2024/photo001.jpg?sign=xxx&type=thumb"
  }
}
```

#### 5. 递归获取目录树

```http
POST /api/alist/tree
Content-Type: application/json

{
  "server": "https://your-alist-server.com",
  "token": "alist-token-xxx",
  "path": "/photos",
  "depth": 3  // 递归深度，默认 3
}
```

**响应：**
```json
{
  "success": true,
  "data": [
    {
      "id": "/photos/2024",
      "name": "2024",
      "path": "/photos/2024",
      "isDir": true,
      "imageCount": 150,
      "children": [
        {
          "id": "/photos/2024/vacation",
          "name": "vacation",
          "path": "/photos/2024/vacation",
          "isDir": true,
          "imageCount": 45,
          "children": []
        }
      ]
    }
  ]
}
```

---

### 分类任务接口

#### 1. 扫描目录

扫描选中的目录，统计图片数量。

```http
POST /api/task/scan
Content-Type: application/json

{
  "alist": {
    "server": "https://your-alist-server.com",
    "token": "alist-token-xxx"
  },
  "paths": ["/photos/2024", "/photos/2023/summer"]
}
```

**响应：**
```json
{
  "success": true,
  "data": {
    "taskId": "scan-uuid-xxx",
    "totalImages": 500,
    "paths": [
      { "path": "/photos/2024", "count": 350 },
      { "path": "/photos/2023/summer", "count": 150 }
    ]
  }
}
```

#### 2. 开始分类任务

```http
POST /api/task/start
Content-Type: application/json

{
  "alist": {
    "server": "https://your-alist-server.com",
    "token": "alist-token-xxx"
  },
  "model": {
    "baseUrl": "https://api.openai.com/v1",
    "apiKey": "sk-xxx",
    "modelName": "gpt-4o",
    "customHeaders": {}
  },
  "settings": {
    "batchSize": 32,
    "thumbSize": 512,
    "outputMode": "json"  // "json" | "csv" | "rename"
  },
  "paths": ["/photos/2024"]
}
```

**响应：**
```json
{
  "success": true,
  "data": {
    "taskId": "classify-uuid-xxx",
    "status": "running"
  }
}
```

#### 3. 获取任务状态

```http
GET /api/task/{taskId}/status
```

**响应：**
```json
{
  "success": true,
  "data": {
    "taskId": "classify-uuid-xxx",
    "status": "running",  // "idle" | "scanning" | "running" | "paused" | "completed" | "error"
    "progress": {
      "total": 500,
      "processed": 150,
      "successful": 145,
      "failed": 5,
      "percentage": 30
    },
    "currentBatch": 5,
    "totalBatches": 16,
    "startTime": "2024-01-15T10:30:00Z",
    "estimatedTimeRemaining": 1200  // 秒
  }
}
```

#### 4. 暂停任务

```http
POST /api/task/{taskId}/pause
```

**响应：**
```json
{
  "success": true,
  "message": "任务已暂停"
}
```

#### 5. 恢复任务

```http
POST /api/task/{taskId}/resume
```

**响应：**
```json
{
  "success": true,
  "message": "任务已恢复"
}
```

#### 6. 停止任务

```http
POST /api/task/{taskId}/stop
```

**响应：**
```json
{
  "success": true,
  "message": "任务已停止"
}
```

---

### 结果管理接口

#### 1. 获取分类结果

```http
GET /api/results/{taskId}?page=1&pageSize=50
```

**响应：**
```json
{
  "success": true,
  "data": {
    "results": [
      {
        "id": "result-uuid-xxx",
        "imagePath": "/photos/2024/photo001.jpg",
        "thumbUrl": "https://alist-server.com/d/photos/2024/photo001.jpg?type=thumb",
        "classification": {
          "category": "风景",
          "subcategory": "海滩",
          "tags": ["日落", "海洋", "沙滩"],
          "description": "一张美丽的海滩日落照片",
          "confidence": 0.95
        },
        "status": "completed",  // "pending" | "completed" | "failed" | "reviewed"
        "processedAt": "2024-01-15T10:35:00Z"
      }
    ],
    "pagination": {
      "page": 1,
      "pageSize": 50,
      "total": 500,
      "totalPages": 10
    }
  }
}
```

#### 2. 更新分类结果（人工审核）

```http
PUT /api/results/{resultId}
Content-Type: application/json

{
  "classification": {
    "category": "人物",
    "subcategory": "家庭照",
    "tags": ["家人", "聚会"],
    "description": "家庭聚会照片"
  },
  "status": "reviewed"
}
```

**响应：**
```json
{
  "success": true,
  "message": "分类结果已更新"
}
```

#### 3. 导出结果

```http
POST /api/results/{taskId}/export
Content-Type: application/json

{
  "format": "json",  // "json" | "csv"
  "includeReviewed": true
}
```

**响应：**
```json
{
  "success": true,
  "data": {
    "downloadUrl": "/api/download/export-xxx.json",
    "expiresAt": "2024-01-15T12:00:00Z"
  }
}
```

---

## 数据结构

### TypeScript 类型定义

```typescript
// AList 配置
interface AListConfig {
  server: string;
  token?: string;
  username?: string;
  password?: string;
}

// AI 模型配置
interface ModelConfig {
  baseUrl: string;
  apiKey: string;
  modelName: string;
  customHeaders?: Record<string, string>;
}

// 分类设置
interface ClassifySettings {
  batchSize: number;      // 12-128
  thumbSize: number;      // 384-1024
  outputMode: 'json' | 'csv' | 'rename';
}

// 任务状态
type TaskStatus = 'idle' | 'scanning' | 'running' | 'paused' | 'completed' | 'error';

// 任务进度
interface TaskProgress {
  total: number;
  processed: number;
  successful: number;
  failed: number;
  percentage: number;
}

// 分类结果
interface ClassificationResult {
  category: string;
  subcategory?: string;
  tags: string[];
  description?: string;
  confidence: number;
}

// 图片结果
interface ImageResult {
  id: string;
  imagePath: string;
  thumbUrl: string;
  classification: ClassificationResult;
  status: 'pending' | 'completed' | 'failed' | 'reviewed';
  processedAt: string;
  error?: string;
}
```

### Python Pydantic 模型

```python
from pydantic import BaseModel
from typing import Optional, List
from enum import Enum

class AListConfig(BaseModel):
    server: str
    token: Optional[str] = None
    username: Optional[str] = None
    password: Optional[str] = None

class ModelConfig(BaseModel):
    baseUrl: str
    apiKey: str
    modelName: str
    customHeaders: Optional[dict] = None

class OutputMode(str, Enum):
    JSON = "json"
    CSV = "csv"
    RENAME = "rename"

class ClassifySettings(BaseModel):
    batchSize: int = 32
    thumbSize: int = 512
    outputMode: OutputMode = OutputMode.JSON

class TaskStatus(str, Enum):
    IDLE = "idle"
    SCANNING = "scanning"
    RUNNING = "running"
    PAUSED = "paused"
    COMPLETED = "completed"
    ERROR = "error"

class ClassificationResult(BaseModel):
    category: str
    subcategory: Optional[str] = None
    tags: List[str] = []
    description: Optional[str] = None
    confidence: float
```

---

## 错误处理

### 错误响应格式

```json
{
  "success": false,
  "error": {
    "code": "ALIST_CONNECTION_FAILED",
    "message": "无法连接到 AList 服务器",
    "details": "Connection timeout after 30 seconds"
  }
}
```

### 错误代码

| 错误代码 | HTTP 状态码 | 描述 |
|---------|------------|------|
| `ALIST_CONNECTION_FAILED` | 502 | 无法连接到 AList 服务器 |
| `ALIST_AUTH_FAILED` | 401 | AList 认证失败 |
| `ALIST_PATH_NOT_FOUND` | 404 | AList 路径不存在 |
| `MODEL_CONNECTION_FAILED` | 502 | 无法连接到 AI 模型服务 |
| `MODEL_AUTH_FAILED` | 401 | AI 模型 API Key 无效 |
| `TASK_NOT_FOUND` | 404 | 任务不存在 |
| `TASK_ALREADY_RUNNING` | 409 | 任务已在运行中 |
| `INVALID_PARAMETERS` | 400 | 请求参数无效 |
| `INTERNAL_ERROR` | 500 | 服务器内部错误 |

---

## 示例实现

### Python FastAPI 基础框架

```python
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
import httpx
import asyncio

app = FastAPI(title="Image Classifier Backend", version="1.0.0")

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# 任务存储（生产环境应使用数据库）
tasks = {}

@app.post("/api/alist/test")
async def test_alist_connection(config: AListConfig):
    try:
        async with httpx.AsyncClient(timeout=30) as client:
            headers = {"Authorization": config.token} if config.token else {}
            response = await client.get(f"{config.server}/api/me", headers=headers)
            if response.status_code == 200:
                return {"success": True, "message": "连接成功"}
            else:
                raise HTTPException(status_code=401, detail="认证失败")
    except httpx.TimeoutException:
        raise HTTPException(status_code=502, detail="连接超时")
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

@app.post("/api/alist/list")
async def list_directory(request: ListRequest):
    try:
        async with httpx.AsyncClient(timeout=30) as client:
            headers = {
                "Authorization": request.token,
                "Content-Type": "application/json"
            }
            response = await client.post(
                f"{request.server}/api/fs/list",
                json={"path": request.path, "refresh": request.refresh},
                headers=headers
            )
            data = response.json()
            if data.get("code") == 200:
                return {"success": True, "data": data.get("data")}
            else:
                raise HTTPException(status_code=400, detail=data.get("message"))
    except Exception as e:
        raise HTTPException(status_code=502, detail=str(e))

# 更多接口实现...
```

---

## WebSocket 实时更新（可选）

对于任务进度的实时更新，可以使用 WebSocket：

```python
from fastapi import WebSocket

@app.websocket("/ws/task/{task_id}")
async def task_progress_ws(websocket: WebSocket, task_id: str):
    await websocket.accept()
    try:
        while True:
            if task_id in tasks:
                task = tasks[task_id]
                await websocket.send_json({
                    "status": task.status,
                    "progress": task.progress.dict()
                })
                if task.status in ["completed", "error"]:
                    break
            await asyncio.sleep(1)
    except Exception:
        pass
    finally:
        await websocket.close()
```

前端连接：

```typescript
const ws = new WebSocket(`ws://localhost:8000/ws/task/${taskId}`);
ws.onmessage = (event) => {
  const data = JSON.parse(event.data);
  updateProgress(data);
};
```

---

## 部署建议

1. **开发环境**：`uvicorn main:app --reload --port 8000`
2. **生产环境**：使用 Gunicorn + Uvicorn workers
3. **Docker 部署**：提供 Dockerfile 和 docker-compose.yml
4. **反向代理**：使用 Nginx 进行负载均衡和 HTTPS

```dockerfile
FROM python:3.11-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install -r requirements.txt
COPY . .
CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
```
