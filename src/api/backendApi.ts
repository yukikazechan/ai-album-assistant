// 后端 API 客户端 / Backend API Client
import { API_BASE } from '@/api/config';
import type { TaskResult } from '@/api/types';

const BACKEND_URL = API_BASE || 'http://localhost:8000';

// ============= Types =============
export interface AListConfigPayload {
    server: string;
    token?: string;
    username?: string;
    password?: string;
    source?: 'alist' | 'local';
}

export interface ModelConfigPayload {
    baseUrl: string;
    apiKey: string;
    model: string;
    provider?: string;
    customHeaders?: Record<string, string>;
}

export interface ClassifySettingsPayload {
    batchSize: number;
    thumbSize: number;
    outputAlbums?: boolean;
    outputSidecar?: boolean;
    albumsRoot?: string;
    outputMode?: string; // Optional or legacy
    customPrompt?: string;
    subcategoryDepth?: number;
    skipProcessed?: boolean;
    concurrency?: number;
    copyConcurrency?: number;
    generateReadme?: boolean;

    language?: string;
    nsfwThreshold?: number;
    taskMode?: 'tag_only' | 'organize' | 'full';  // 任务模式
}

export interface ScanRequest {
    alist: AListConfigPayload;
    paths: string[];
}

export interface StartTaskRequest {
    alist: AListConfigPayload;
    model: ModelConfigPayload;
    settings: ClassifySettingsPayload;
    paths: string[];
    taskMode?: 'tag_only' | 'organize' | 'full';  // 任务模式
}

export interface TaskProgress {
    total: number;
    processed: number;
    successful: number;
    failed: number;
    percentage: number;
}

export interface TaskStatus {
    taskId: string;
    status: 'idle' | 'scanning' | 'running' | 'paused' | 'completed' | 'error';
    progress?: TaskProgress;
    currentBatch?: number;
    totalBatches?: number;
    startTime?: string;
    estimatedTimeRemaining?: number;
    error?: string;
}

export interface FsItem {
    name: string;
    size: number;
    is_dir: boolean;
    modified: string;
    thumb?: string;
}

export interface SavedConfig {
    alist?: {
        server: string;
        token?: string;
        username?: string;
        password?: string;
    };
    ai?: ModelConfigPayload;
    model?: { // Legacy?
        baseUrl: string;
        apiKey: string;
        modelName: string;
    };
    settings?: {
        batchSize: number;
        thumbSize: number;
        outputAlbums: boolean;
        outputSidecar: boolean;
        albumsRoot: string;
        lastSelectedPath?: string;
        skipProcessed?: boolean;
        customPrompt?: string;
        subcategoryDepth?: number;
        concurrency?: number;
        copyConcurrency?: number;
        generateReadme?: boolean;
        language?: string;

        sourceMode?: 'alist' | 'local';
        nsfwThreshold?: number;
        fastMode?: boolean;

        categories?: string;
        subcategoryHints?: string;
        tagHints?: string;
    };
}

export interface AvailableModel {
    id: string;
    name: string;
    provider: string;
}

// ============= AList API =============
export async function testAListConnection(config: AListConfigPayload): Promise<boolean> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/alist/test`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(config),
        });
        const data = await res.json();
        return data.success === true;
    } catch {
        return false;
    }
}

export async function loginAList(config: AListConfigPayload): Promise<string | null> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/alist/login`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(config),
        });
        const data = await res.json();
        return data.success ? data.token : null;
    } catch {
        return null;
    }
}

export async function listAListDir(config: AListConfigPayload, path: string): Promise<FsItem[]> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/alist/list`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
                server: config.server,
                token: config.token,
                path,
                refresh: false,
            }),
        });
        const data = await res.json();
        return data.success ? (data.data?.content || []) : [];
    } catch {
        return [];
    }
}

// ============= Task API =============
export async function scanDirectories(request: ScanRequest): Promise<TaskStatus | null> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/task/scan`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(request),
        });
        const data = await res.json();
        return data.success ? data.data : null;
    } catch {
        return null;
    }
}

export async function startClassification(request: StartTaskRequest): Promise<TaskStatus | null> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/task/start`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(request),
        });
        const data = await res.json();
        return data.success ? data.data : null;
    } catch {
        return null;
    }
}

export async function getTaskStatus(taskId: string): Promise<TaskStatus | null> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/task/${taskId}/status`);
        const data = await res.json();
        return data.success ? data.data : null;
    } catch {
        return null;
    }
}

export async function stopTask(taskId: string): Promise<boolean> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/task/${taskId}/stop`, { method: 'POST' });
        const data = await res.json();
        return data.success;
    } catch {
        return false;
    }
}

export async function getAllTasks(): Promise<TaskStatus[]> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/task`);
        const data = await res.json();
        return data.success ? data.data : [];
    } catch {
        return [];
    }
}

export async function pauseTask(taskId: string): Promise<boolean> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/task/${taskId}/pause`, { method: 'POST' });
        const data = await res.json();
        return data.success;
    } catch {
        return false;
    }
}

export async function resumeTask(taskId: string): Promise<boolean> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/task/${taskId}/resume`, { method: 'POST' });
        const data = await res.json();
        return data.success;
    } catch {
        return false;
    }
}

export async function clearDatabase(): Promise<{ success: boolean; message: string; count?: number }> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/task/clear-database`, { method: 'POST' });
        return await res.json();
    } catch {
        return { success: false, message: 'Network error' };
    }
}

export async function clearFolderData(folderPath: string): Promise<{ success: boolean; deleted?: number }> {
    try {
        // Get all images under this folder first, then delete their records
        const res = await fetch(`${BACKEND_URL}/api/results/delete`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ paths: [folderPath] })
        });
        return await res.json();
    } catch {
        return { success: false };
    }
}



export async function getTaskResults(taskId: string, page: number = 1, limit: number = 50): Promise<TaskResult[]> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/results/${taskId}?page=${page}&limit=${limit}`);
        const data = await res.json();
        return data.success ? data.data.items : [];
    } catch {
        return [];
    }
}

export async function getAllTaskResults(taskId: string): Promise<TaskResult[]> {
    // For simple use cases, maybe fetch all at once or handle pagination?
    // Let's implement a loop if needed, or just fetch first page with large limit.
    return getTaskResults(taskId, 1, 1000);
}

// ============= Config API =============
export async function loadSavedConfig(): Promise<SavedConfig | null> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/config`);
        const data = await res.json();
        return data.success ? data.data : null;
    } catch {
        return null;
    }
}

export async function saveAListConfig(config: AListConfigPayload): Promise<boolean> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/config/alist`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(config),
        });
        const data = await res.json();
        return data.success;
    } catch {
        return false;
    }
}

export async function saveModelConfig(config: ModelConfigPayload): Promise<boolean> {
    console.log('[backendApi] saveModelConfig called with:', JSON.stringify(config).substring(0, 200));
    try {
        const res = await fetch(`${BACKEND_URL}/api/config/ai`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(config),
        });
        const data = await res.json();
        console.log('[backendApi] saveModelConfig response:', data);
        return data.success !== false;
    } catch (e) {
        console.error('[backendApi] saveModelConfig error:', e);
        return false;
    }
}

export interface ClassifySettingsPayloadForSave {
    batchSize: number;
    thumbSize: number;
    outputAlbums: boolean;
    outputSidecar: boolean;
    albumsRoot: string;
    customPrompt?: string;
    subcategoryDepth?: number;
    lastSelectedPath?: string;
    skipProcessed?: boolean;
    concurrency?: number;
    copyConcurrency?: number;
    generateReadme?: boolean;
    language?: string;
    fastMode?: boolean;

    sourceMode?: 'alist' | 'local';
    nsfwThreshold?: number;
    categories?: string;
    subcategoryHints?: string;
    tagHints?: string;
}

export async function saveSettingsConfig(config: ClassifySettingsPayloadForSave): Promise<boolean> {
    try {
        console.log('[backendApi] Saving settings:', config);
        const res = await fetch(`${BACKEND_URL}/api/config/settings`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(config),
        });
        const data = await res.json();
        console.log('[backendApi] Save result:', data);
        return data.success;
    } catch (e) {
        console.error('[backendApi] Save failed:', e);
        return false;
    }
}

export async function fetchModelsFromAPI(baseUrl: string, apiKey: string): Promise<AvailableModel[]> {
    try {
        const res = await fetch(`${BACKEND_URL}/api/config/models`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ baseUrl, apiKey }),
        });
        const data = await res.json();
        return data.success ? data.data : [];
    } catch {
        return [];
    }
}
