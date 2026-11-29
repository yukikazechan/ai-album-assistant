import { AListConfig, FsItem, FolderNode } from './types';

const ALIST_ENDPOINTS = {
  login: '/api/auth/login',
  list: '/api/fs/list',
  get: '/api/fs/get',
};

export class AListClient {
  private baseUrl: string;
  private token: string | null = null;

  constructor(config: AListConfig) {
    // 移除末尾斜杠
    this.baseUrl = config.serverUrl.replace(/\/+$/, '');
    if (config.authType === 'token' && config.token) {
      this.token = config.token;
    }
  }

  // 登录获取 token
  async login(username: string, password: string): Promise<string> {
    const response = await fetch(`${this.baseUrl}${ALIST_ENDPOINTS.login}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password }),
    });

    const data = await response.json();
    if (data.code !== 200) {
      throw new Error(data.message || '登录失败');
    }

    this.token = data.data.token;
    return this.token;
  }

  // 设置 token
  setToken(token: string) {
    this.token = token;
  }

  // 获取当前 token
  getToken(): string | null {
    return this.token;
  }

  // 获取请求头
  private getHeaders(): Record<string, string> {
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
    };
    if (this.token) {
      headers['Authorization'] = this.token;
    }
    return headers;
  }

  // 列出目录内容
  async listDir(path: string): Promise<FsItem[]> {
    const response = await fetch(`${this.baseUrl}${ALIST_ENDPOINTS.list}`, {
      method: 'POST',
      headers: this.getHeaders(),
      body: JSON.stringify({
        path,
        password: '',
        page: 1,
        per_page: 0, // 0 表示获取全部
        refresh: false,
      }),
    });

    const data = await response.json();
    if (data.code !== 200) {
      throw new Error(data.message || '获取目录失败');
    }

    const content = data.data?.content || [];
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    return content.map((item: any) => ({
      name: item.name,
      path: path === '/' ? `/${item.name}` : `${path}/${item.name}`,
      size: item.size || 0,
      is_dir: item.is_dir,
      modified: item.modified,
      thumb: item.thumb,
      type: item.type,
    }));
  }

  // 获取文件/目录信息
  async getInfo(path: string): Promise<FsItem> {
    const response = await fetch(`${this.baseUrl}${ALIST_ENDPOINTS.get}`, {
      method: 'POST',
      headers: this.getHeaders(),
      body: JSON.stringify({ path, password: '' }),
    });

    const data = await response.json();
    if (data.code !== 200) {
      throw new Error(data.message || '获取信息失败');
    }

    return {
      name: data.data.name,
      path,
      size: data.data.size || 0,
      is_dir: data.data.is_dir,
      modified: data.data.modified,
      thumb: data.data.thumb,
      type: data.data.type,
    };
  }

  // 获取文件文本内容 (用于读取 readme.md)
  async getFileContent(path: string): Promise<string | null> {
    try {
      // First get the raw_url via /api/fs/get
      const response = await fetch(`${this.baseUrl}${ALIST_ENDPOINTS.get}`, {
        method: 'POST',
        headers: this.getHeaders(),
        body: JSON.stringify({ path, password: '' }),
      });

      const data = await response.json();
      if (data.code !== 200 || !data.data?.raw_url) {
        return null;
      }

      // Fetch the actual content from raw_url
      const contentResponse = await fetch(data.data.raw_url);
      if (!contentResponse.ok) {
        return null;
      }

      return await contentResponse.text();
    } catch (e) {
      console.warn('[AListClient] Failed to get file content:', path, e);
      return null;
    }
  }

  // 递归构建文件夹树（只获取一层，懒加载）
  async buildFolderTree(path: string): Promise<FolderNode[]> {
    const items = await this.listDir(path);

    const folders: FolderNode[] = [];
    let imageCount = 0;

    for (const item of items) {
      if (item.is_dir) {
        folders.push({
          name: item.name,
          path: item.path,
          isLoaded: false,
          isExpanded: false,
        });
      } else if (this.isImageFile(item.name)) {
        imageCount++;
      }
    }

    // 为父节点设置图片数量（如果需要）
    return folders.map(f => ({ ...f, imageCount: undefined }));
  }

  // 获取目录下的所有图片
  async getImages(path: string): Promise<FsItem[]> {
    const items = await this.listDir(path);
    return items.filter(item => !item.is_dir && this.isImageFile(item.name));
  }

  // 获取目录下的图片数量
  async countImages(path: string): Promise<number> {
    const items = await this.listDir(path);
    return items.filter(item => !item.is_dir && this.isImageFile(item.name)).length;
  }

  // 判断是否是图片文件
  private isImageFile(name: string): boolean {
    const ext = name.split('.').pop()?.toLowerCase() || '';
    const imageExtensions = [
      'jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp', 'tiff', 'tif',
      'avif', 'jxl', 'heic', 'heif', 'svg', 'ico'
    ];
    return imageExtensions.includes(ext);
  }

  // 获取缩略图 URL
  getThumbUrl(path: string): string {
    return `${this.baseUrl}/d${path}?type=thumb`;
  }

  // 获取文件下载 URL
  getDownloadUrl(path: string): string {
    return `${this.baseUrl}/d${path}`;
  }

  // 测试连接
  async testConnection(): Promise<boolean> {
    try {
      await this.listDir('/');
      return true;
    } catch {
      return false;
    }
  }

  // 删除文件/文件夹
  async delete(dirPath: string, names: string[]): Promise<{ success: boolean; message?: string }> {
    try {
      const response = await fetch(`${this.baseUrl}/api/fs/remove`, {
        method: 'POST',
        headers: this.getHeaders(),
        body: JSON.stringify({ dir: dirPath, names })
      });
      const data = await response.json();
      return { success: data.code === 200, message: data.message };
    } catch (e) {
      return { success: false, message: String(e) };
    }
  }

  // 移动文件
  async move(srcDir: string, dstDir: string, names: string[]): Promise<{ success: boolean; message?: string }> {
    try {
      const response = await fetch(`${this.baseUrl}/api/fs/move`, {
        method: 'POST',
        headers: this.getHeaders(),
        body: JSON.stringify({ src_dir: srcDir, dst_dir: dstDir, names })
      });
      const data = await response.json();
      return { success: data.code === 200, message: data.message };
    } catch (e) {
      return { success: false, message: String(e) };
    }
  }

  // 复制文件
  async copy(srcDir: string, dstDir: string, names: string[]): Promise<{ success: boolean; message?: string }> {
    try {
      const response = await fetch(`${this.baseUrl}/api/fs/copy`, {
        method: 'POST',
        headers: this.getHeaders(),
        body: JSON.stringify({ src_dir: srcDir, dst_dir: dstDir, names })
      });
      const data = await response.json();
      return { success: data.code === 200, message: data.message };
    } catch (e) {
      return { success: false, message: String(e) };
    }
  }
}

// 全局客户端实例
let clientInstance: AListClient | null = null;

export function getAListClient(): AListClient | null {
  return clientInstance;
}

export function createAListClient(config: AListConfig): AListClient {
  clientInstance = new AListClient(config);
  return clientInstance;
}

export function clearAListClient() {
  clientInstance = null;
}
