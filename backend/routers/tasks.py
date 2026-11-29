from fastapi import APIRouter, HTTPException
from schemas import ScanRequest, StartTaskRequest
from services.task_manager import task_manager

router = APIRouter(prefix="/api/task", tags=["Task"])

@router.post("/scan")
async def scan_directory(request: ScanRequest):
    try:
        task = await task_manager.scan_directory(request)
        return {"success": True, "data": task}
    except Exception as e:
        return {"success": False, "message": str(e)}

@router.post("/start")
async def start_task(request: StartTaskRequest):
    try:
        task = await task_manager.start_task(request)
        return {"success": True, "data": task}
    except Exception as e:
        return {"success": False, "message": str(e)}

@router.get("/{taskId}/status")
async def get_task_status(taskId: str):
    task = task_manager.get_task_status(taskId)
    if not task:
        raise HTTPException(status_code=404, detail="Task not found")
    return {"success": True, "data": task}

@router.post("/{taskId}/stop")
async def stop_task(taskId: str):
    task_manager.stop_task(taskId)
    return {"success": True, "message": "Task stopped"}

@router.post("/{taskId}/pause")
async def pause_task(taskId: str):
    task_manager.pause_task(taskId)
    return {"success": True, "message": "Task paused"}

@router.post("/{taskId}/resume")
async def resume_task(taskId: str):
    task_manager.resume_task(taskId)
    return {"success": True, "message": "Task resumed"}

@router.get("")
async def list_tasks():
    tasks = task_manager.get_all_tasks()
    # Sort by start time desc
    tasks.sort(key=lambda x: x.startTime, reverse=True)
    return {"success": True, "data": tasks}

@router.post("/clear-database")
async def clear_database():
    """清除所有任务和结果数据 / Clear all tasks and results"""
    try:
        count = task_manager.clear_all_data()
        return {"success": True, "message": f"已清除 {count} 条记录", "count": count}
    except Exception as e:
        return {"success": False, "message": str(e)}
