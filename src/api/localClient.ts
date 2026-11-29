
import { FsItem, FolderNode } from './types';
import { API_BASE } from './config';

export class LocalClient {
    private baseUrl: string = API_BASE || 'http://localhost:8000'; // Assuming standard backend port

    constructor(serverUrl?: string) {
        if (serverUrl) this.baseUrl = serverUrl;
    }

    // 列出本地目录内容
    async listDir(path: string): Promise<FsItem[]> {
        const response = await fetch(`${this.baseUrl}/api/local/list`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ path }),
        });

        const data = await response.json();
        if (data.code !== 200) {
            throw new Error(data.message || '获取目录失败');
        }

        const items = data.data || [];
        // Map backend response to FsItem
        // Note: Local backend returns 'classification' metadata already merged!
        // eslint-disable-next-line @typescript-eslint/no-explicit-any
        return items.map((item: any) => ({
            name: item.name,
            path: item.path,
            size: item.size,
            is_dir: item.is_dir,
            modified: item.modified,
            thumb: !item.is_dir ? `${this.baseUrl}/api/local/file?path=${encodeURIComponent(item.path)}&thumb=true&size=300` : undefined,
            type: item.is_dir ? 1 : 0, // 1 for dir? AList type ID assumption
            imageCount: item.imageCount,
            extra: {
                classification: item.classification // Attach DB metadata
            }
        }));
    }

    // 获取文件下载链接 (Local serves directly via stream endpoint)
    getDownloadUrl(path: string): string {
        return `${this.baseUrl}/api/local/file?path=${encodeURIComponent(path)}`;
    }

    getThumbUrl(path: string): string {
        return `${this.baseUrl}/api/local/file?path=${encodeURIComponent(path)}&thumb=true&size=300`;
    }

    // Local mode doesn't need readme fetching, but interface might demand it
    async getFileContent(path: string): Promise<string | null> {
        // Optional: implement if we want to read local readme too
        // For now, return null as "Local Mode" uses DB tags
        return null;
    }

    async testConnection(): Promise<boolean> {
        try {
            await fetch(`${this.baseUrl}/`);
            return true;
        } catch {
            return false;
        }
    }
}

// Singleton helper similar to AListClient
let localClientInstance: LocalClient | null = null;

export function getLocalClient(): LocalClient {
    if (!localClientInstance) {
        localClientInstance = new LocalClient();
    }
    return localClientInstance;
}
