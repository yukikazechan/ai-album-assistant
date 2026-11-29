from sqlalchemy.orm import Session
from models import TaskModel, ImageResultModel
from schemas import TaskResponse, TaskStatus, TaskProgress, ImageResult, ClassificationResult
import json

def task_to_schema(model: TaskModel) -> TaskResponse:
    return TaskResponse(
        taskId=model.id,
        status=TaskStatus(model.status),
        progress=TaskProgress(
            total=model.total,
            processed=model.processed,
            successful=model.successful,
            failed=model.failed,
            percentage=model.percentage
        ),
        startTime=model.start_time,
        currentBatch=model.current_batch,
        totalBatches=model.total_batches,
        error=model.error
    )

def result_to_schema(model: ImageResultModel) -> ImageResult:
    return ImageResult(
        id=model.id,
        imagePath=model.image_path,
        thumbUrl=model.thumb_url,
        status=model.status,
        processedAt=model.processed_at,
        classification=ClassificationResult(
            category=model.category,
            subcategory=model.subcategory,
            tags=json.loads(model.tags) if isinstance(model.tags, str) else (model.tags or []),
            description=model.description,
            confidence=model.confidence
        ),
        size=model.size or 0,
        md5=model.md5
    )
