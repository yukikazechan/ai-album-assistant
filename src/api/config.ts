
// Detect environment
// In Production (Tauri packaged), we use absolute URL to local backend.
// In Development, we use relative path to use Vite Proxy.
const isProd = import.meta.env.PROD;

export const API_BASE = isProd ? 'http://localhost:8000' : '';

export const getApiUrl = (path: string) => {
    // If path starts with http, return as is
    if (path.startsWith('http')) return path;
    // ensure path starts with /
    const cleanPath = path.startsWith('/') ? path : `/${path}`;
    return `${API_BASE}${cleanPath}`;
};
