from pydantic import BaseModel, Field
from typing import Optional, List, Dict, Any
from enum import Enum

# --- AList Models ---
class AListConfig(BaseModel):
    server: str
    token: Optional[str] = None
    username: Optional[str] = None
    password: Optional[str] = None
    source: Optional[str] = "alist"

AListConfigPayload = AListConfig

class ListRequest(BaseModel):
    server: str
    token: Optional[str] = None
    path: str
    refresh: bool = False

class GetRequest(BaseModel):
    server: str
    token: Optional[str] = None
    path: str

class TreeRequest(BaseModel):
    server: str
    token: Optional[str] = None
    path: str
    depth: int = 3

# --- Task & AI Models ---
class ModelConfig(BaseModel):
    baseUrl: str
    apiKey: str
    modelName: str = Field(..., alias="model")
    provider: str = "openai"
    customHeaders: Optional[Dict[str, str]] = None

class OutputMode(str, Enum):
    JSON = "json"
    CSV = "csv"
    RENAME = "rename"

class TaskMode(str, Enum):
    """任务模式 - 用于两轮分类系统"""
    TAG_ONLY = "tag_only"      # Phase 1: 仅打标签，不移动文件
    ORGANIZE = "organize"      # Phase 2+3: 规范化后整理已标签文件
    FULL = "full"              # 完整流程 (默认，兼容旧行为)

class MoveMode(str, Enum):
    """文件操作模式"""
    COPY = "copy"   # 复制文件
    MOVE = "move"   # 移动文件

class ClassifySettings(BaseModel):
    batchSize: int = 32
    thumbSize: int = 512
    outputAlbums: bool = True
    outputSidecar: bool = False
    albumsRoot: str = "/Albums"
    customPrompt: Optional[str] = None  # 用户自定义 AI prompt
    subcategoryDepth: int = 1  # 子分类层级深度
    lastSelectedPath: Optional[str] = None  # 最后选择的路径
    skipProcessed: bool = True # 跳过已处理文件
    concurrency: int = 3 # AI 并发批次数
    copyConcurrency: int = 5 # 文件复制并发数
    generateReadme: bool = False # 生成 readme.md
    language: str = "Chinese" # 标签语言
    sourceMode: Optional[str] = "alist" # 数据源模式: 'alist' 或 'local'
    fastMode: bool = False # 快速模式：并发处理（可能命名不一致）
    nsfwThreshold: float = 0.7 # NSFW 模糊阈值
    thumbSize: int = 768 # 发送给 AI 的最大长边像素 (默认 768)
    normBatchSize: int = 100 # 规范化每批处理的分类数 (25-500)
    moveMode: MoveMode = MoveMode.COPY  # 文件操作模式：复制或移动


class ScanRequest(BaseModel):
    alist: AListConfig
    paths: List[str]

class StartTaskRequest(BaseModel):
    alist: AListConfig
    model: ModelConfig
    settings: ClassifySettings
    paths: List[str]
    taskMode: TaskMode = TaskMode.FULL  # 任务模式，默认完整流程

class TaskStatus(str, Enum):
    IDLE = "idle"
    SCANNING = "scanning"
    RUNNING = "running"
    PAUSED = "paused"
    COMPLETED = "completed"
    ERROR = "error"

class TaskProgress(BaseModel):
    total: int
    processed: int
    successful: int
    failed: int
    percentage: float

class TaskResponse(BaseModel):
    taskId: str
    status: TaskStatus
    progress: Optional[TaskProgress] = None
    currentBatch: Optional[int] = None
    totalBatches: Optional[int] = None
    startTime: Optional[str] = None
    estimatedTimeRemaining: Optional[int] = None
    error: Optional[str] = None

# --- Result Models ---
class ClassificationResult(BaseModel):
    category: Optional[str] = None
    subcategory: Optional[str] = None
    tags: List[str] = []
    description: Optional[str] = None
    confidence: float = 0.0

class ImageResult(BaseModel):
    id: str
    imagePath: str
    thumbUrl: Optional[str] = None
    status: str
    processedAt: str
    classification: Optional[ClassificationResult] = None
    size: int = 0
    md5: Optional[str] = None
    error: Optional[str] = None

class ResultUpdateRequest(BaseModel):
    classification: ClassificationResult
    status: str

class ExportRequest(BaseModel):
    format: str
    includeReviewed: bool
