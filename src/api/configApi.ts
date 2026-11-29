// 后端配置 API 客户端 / Backend Config API Client
import { API_BASE } from '@/api/config';

const BACKEND_URL = API_BASE || 'http://localhost:8000';

export interface SavedAListConfig {
    server: string;
    token?: string;
    username?: string;
    password?: string;
}

export interface SavedModelConfig {
    baseUrl: string;
    apiKey: string;
    modelName: string;
}

export interface SavedAppConfig {
    alist?: SavedAListConfig;
    model?: SavedModelConfig;
}

// 获取保存的配置 / Get saved config
export async function loadConfig(): Promise<SavedAppConfig | null> {
    try {
        const response = await fetch(`${BACKEND_URL}/api/config`);
        const data = await response.json();
        if (data.success) {
            return data.data;
        }
        return null;
    } catch (error) {
        console.error('加载配置失败:', error);
        return null;
    }
}

// 保存 AList 配置 / Save AList config
export async function saveAListConfig(config: SavedAListConfig): Promise<boolean> {
    console.log('[configApi] saveAListConfig 被调用，参数:', {
        server: config.server,
        hasToken: !!config.token,
        tokenLength: config.token?.length,
        username: config.username,
    });
    try {
        const body = JSON.stringify(config);
        console.log('[configApi] 请求体:', body.substring(0, 200));

        const response = await fetch(`${BACKEND_URL}/api/config/alist`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: body,
        });
        const data = await response.json();
        console.log('[configApi] 响应:', data);
        return data.success;
    } catch (error) {
        console.error('保存配置失败:', error);
        return false;
    }
}

// 保存模型配置 / Save model config
import { ModelConfig } from './types';

export async function getAIConfig(): Promise<ModelConfig | null> {
    try {
        const response = await fetch(`${BACKEND_URL}/api/config/ai`);
        if (!response.ok) return null;
        return await response.json();
    } catch (error) {
        console.error('获取 AI 配置失败:', error);
        return null;
    }
}

export async function saveAIConfig(config: ModelConfig): Promise<boolean> {
    try {
        const response = await fetch(`${BACKEND_URL}/api/config/ai`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(config),
        });
        const data = await response.json();
        return data.success === true; // Backend returns {success: true, config: ...}
    } catch (error) {
        console.error('保存 AI 配置失败:', error);
        return false;
    }
}

