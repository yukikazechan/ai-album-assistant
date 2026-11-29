import { useState, useCallback, useMemo, useEffect } from 'react';
import { getAListClient, createAListClient, clearAListClient } from '@/api/alistClient';
import { getLocalClient } from '@/api/localClient';
import { AListConfig, FolderNode, ImageAsset } from '@/api/types';
import { mockFolderTree, mockImages } from '@/api/mockData';
import { toast } from '@/hooks/use-toast';
import { saveAListConfig } from '@/api/configApi';

// Abstract Client Interface for switching
interface FileItem {
    name: string;
    path: string;
    is_dir: boolean;
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    [key: string]: any;
}

interface FileClient {
    listDir(path: string): Promise<FileItem[]>;
    getThumbUrl(path: string): string;
    getFileContent(path: string): Promise<string | null>;
    testConnection(): Promise<boolean>;
}

export function useFileBrowser() {
    const [isConnected, setIsConnected] = useState(false);
    const [isTesting, setIsTesting] = useState(false);
    const [folderTree, setFolderTree] = useState<FolderNode[]>(mockFolderTree);
    const [images, setImages] = useState<ImageAsset[]>(mockImages);
    const [isLoadingTree, setIsLoadingTree] = useState(false);
    const [isLoadingImages, setIsLoadingImages] = useState(false);

    const [currentSource, setCurrentSource] = useState<'alist' | 'local'>('alist');
    const [folders, setFolders] = useState<{ name: string; path: string }[]>([]);

    // Helper to get active client based on config source
    const getClient = useCallback((): FileClient | null => {
        // We rely on globally stored configs or singletons
        // But since getAListClient() checks its own singleton, we check config first?
        // Ideally we need the current Source state.
        // For now, let's assume if AListClient has token, use it? No, conflict.
        // We need to know which mode is active.

        // Better strategy: The component passes 'source' or we store it in state?
        // Let's store 'currentSource' in state.
        return currentSource === 'local' ? getLocalClient() : getAListClient();
    }, [currentSource]);

    // Load Images Logic (Dual Mode)
    const loadImages = useCallback(async (path: string) => {
        let client: FileClient | null = null;
        if (currentSource === 'local') {
            client = getLocalClient();
        } else {
            client = getAListClient();
        }

        if (!client) return;

        setIsLoadingImages(true);
        try {
            const items = await client.listDir(path);

            // Extract folders
            setFolders(items.filter(item => item.is_dir).map(item => ({
                name: item.name,
                path: item.path
            })));

            const imageItems = items.filter(item => !item.is_dir && isImageFile(item.name));

            // Dual Strategy:
            // Local: Metadata is already in `item.extra.classification`.
            // AList: Metadata needs to be fetched from `readme.md`.

            const initialAssets: ImageAsset[] = imageItems.map((item) => {
                // Check for attached metadata (Local mode)
                const attachedMeta = item.extra?.classification;

                const asset: ImageAsset = {
                    id: `${path}/${item.name}`,
                    path: item.path,
                    name: item.name,
                    size: item.size,
                    format: getFileExtension(item.name),
                    modified: item.modified,
                    thumbUrl: item.thumb || client!.getThumbUrl(item.path),
                    status: attachedMeta ? 'labeled' : 'new',
                };

                if (attachedMeta) {
                    asset.label = {
                        category: attachedMeta.category,
                        subcategory: attachedMeta.subcategory,
                        album: attachedMeta.subcategory || 'Uncategorized',
                        tags: attachedMeta.tags,
                        description: attachedMeta.description,
                        caption: attachedMeta.description,
                        confidence: attachedMeta.confidence
                    };
                }

                return asset;
            });

            setImages(initialAssets);
            setIsLoadingImages(false); // Optimistic finish

            // If AList mode, fetch labels from DB batch API (primary) and readme.md (fallback)
            if (currentSource === 'alist') {
                // Phase 2a: Fetch from database via batch API
                try {
                    const paths = initialAssets.map(img => img.path);
                    if (paths.length > 0) {
                        const { getApiUrl } = await import('@/api/config');
                        const response = await fetch(getApiUrl('/api/results/batch'), {
                            method: 'POST',
                            headers: { 'Content-Type': 'application/json' },
                            body: JSON.stringify({ paths })
                        });
                        const data = await response.json();

                        if (data.success && data.data) {
                            const labelMap: Record<string, { category?: string; subcategory?: string; tags?: string[]; description?: string; confidence?: number }> = data.data;

                            if (Object.keys(labelMap).length > 0) {
                                console.log('[useFileBrowser] Loaded', Object.keys(labelMap).length, 'labels from DB for AList');
                                setImages(prev => prev.map(img => {
                                    const meta = labelMap[img.path];
                                    if (meta && meta.category) {
                                        return {
                                            ...img,
                                            status: 'labeled',
                                            label: {
                                                category: meta.category || '',
                                                subcategory: meta.subcategory || '',
                                                album: meta.subcategory || 'Uncategorized',
                                                tags: meta.tags || [],
                                                description: meta.description || '',
                                                caption: meta.description || '',
                                                confidence: meta.confidence || 0
                                            }
                                        };
                                    }
                                    return img;
                                }));
                            }
                        }
                    }
                } catch (e) { console.error('[useFileBrowser] Batch label fetch error:', e); }

                // Phase 2b: Fallback/supplement from readme.md
                try {
                    const readmePath = path === '/' ? '/readme.md' : `${path}/readme.md`;
                    const readmeContent = await client.getFileContent(readmePath);

                    if (readmeContent) {
                        const { parseReadmeContent } = await import('@/utils/readmeParser');
                        const metadataMap = parseReadmeContent(readmeContent);

                        if (metadataMap.size > 0) {
                            console.log('[useFileBrowser] Async loaded readme.md for AList');
                            setImages(prev => prev.map(img => {
                                // Only apply if not already labeled from DB
                                if (img.label?.category) return img;

                                const meta = metadataMap.get(img.name);
                                if (meta) {
                                    return {
                                        ...img,
                                        status: 'labeled',
                                        label: {
                                            category: meta.category,
                                            subcategory: meta.subcategory,
                                            album: meta.subcategory || 'Uncategorized',
                                            tags: meta.tags,
                                            description: meta.description,
                                            caption: meta.description,
                                            confidence: meta.confidence
                                        }
                                    };
                                }
                                return img;
                            }));
                        }
                    }
                } catch (e) { /* Ignore readme errors */ }
            }

        } catch (error) {
            const message = error instanceof Error ? error.message : '加载图片失败';
            toast({ title: '加载失败', description: message, variant: 'destructive' });
            setIsLoadingImages(false);
        }
    }, [currentSource]);

    // Load Tree
    const loadRootFolders = useCallback(async () => {
        let client: FileClient | null = null;
        if (currentSource === 'local') client = getLocalClient();
        else client = getAListClient();

        if (!client) return;

        setIsLoadingTree(true);
        try {
            const items = await client.listDir(currentSource === 'local' ? '/' : '/'); // Path '/' works for both?
            // Note: Local '/' -> drives list

            const folders = items.filter(item => item.is_dir);
            const tree: FolderNode[] = folders.map(f => ({
                name: f.name,
                path: f.path,
                isLoaded: false,
                isExpanded: false,
                imageCount: f.imageCount
            }));
            setFolderTree(tree);
        } catch (e) {
            console.error(e);
            toast({ title: '加载目录失败', variant: 'destructive' });
        } finally {
            setIsLoadingTree(false);
        }
    }, [currentSource]);

    // Expand Folder
    const expandFolder = useCallback(async (path: string) => {
        const client = currentSource === 'local' ? getLocalClient() : getAListClient();
        if (!client) return [];

        try {
            const items = await client.listDir(path);
            const folders = items.filter(i => i.is_dir);
            const children: FolderNode[] = folders.map(f => ({
                name: f.name,
                path: f.path,
                isLoaded: false,
                isExpanded: false,
                imageCount: f.imageCount
            }));

            setFolderTree(prev => updateTreeNode(prev, path, { children, isLoaded: true, isExpanded: true }));
            return children;
        } catch (e) {
            console.error(e);
            return [];
        }
    }, [currentSource]);

    // Connect Logic
    const connect = useCallback(async (config: AListConfig): Promise<boolean> => {
        setIsTesting(true);
        try {
            // Set Source
            const source = config.source || 'alist';
            setCurrentSource(source);

            let success = false;
            if (source === 'local') {
                const client = getLocalClient();
                success = await client.testConnection();
            } else {
                const client = createAListClient(config);
                if (config.authType === 'password' && config.username && config.password) {
                    await client.login(config.username, config.password);
                } else if (config.token) {
                    client.setToken(config.token);
                }
                success = await client.testConnection();
            }

            if (success) {
                setIsConnected(true);
                toast({ title: source === 'local' ? '本地模式已连接' : 'AList 连接成功' });

                // Save Config
                saveAListConfig({
                    server: config.serverUrl,
                    token: config.token,
                    username: config.username,
                    password: config.password,
                    // We need to save 'source' too! Update backend API payload type later?
                    // backend configApi.ts expects AListConfigPayload. 
                    // We might need to overload 'server' field or add 'source' to payload. 
                    // For now, rely on local state or saving 'local' as server URL?
                });

                // Load Roots
                // We need to wait for state update? NO, use variable
                // But loadRootFolders depends on currentSource state...
                // Force call with explicit knowledge?
                // Refactor loadRootFolders to take client?

                // Workaround: Call logic directly here or use useEffect
            } else {
                toast({ title: '连接失败', variant: 'destructive' });
            }
            return success;
        } catch (e) {
            toast({ title: '连接错误', variant: 'destructive' });
            return false;
        } finally {
            setIsTesting(false);
        }
    }, []);

    // Expand To Path (Recursive)
    const expandToPath = useCallback(async (path: string) => {
        // Normalize path separators
        const normalizedPath = path.replace(/\\/g, '/');
        const parts = normalizedPath.split('/').filter(p => p);

        let currentPath = '';
        for (let i = 0; i < parts.length; i++) {
            const part = parts[i];

            // Handle Drive Letter Root (D:) -> D:/
            if (i === 0 && part.includes(':')) {
                currentPath = part + '/';
            } else {
                // Determine separator: if currentPath implies root, logic differs?
                // Actually, if currentPath is "D:/", joining with "Albums" -> "D:/Albums"
                // If currentPath is "/Users", joining -> "/Users/Name"

                if (currentPath.endsWith('/')) {
                    currentPath += part;
                } else {
                    currentPath += '/' + part;
                }
            }

            try {
                // Only expand if likely a directory (not just leaf?)
                // Actually expand everything on the path except maybe the very last one if it's a file?
                // But path argument is usually a folder path in this app.
                await expandFolder(currentPath);
            } catch (e) {
                // Ignore errors
            }
        }
        return true;
    }, [expandFolder]);

    // Sync loadRootFolders with connection/source change
    useEffect(() => {
        if (isConnected) {
            loadRootFolders();
        }
    }, [currentSource, isConnected, loadRootFolders]);

    return {
        isConnected,
        isTesting,
        isLoadingTree,
        isLoadingImages,
        folderTree,
        images,
        connect,
        disconnect: () => { setIsConnected(false); clearAListClient(); },
        expandFolder,
        expandToPath,
        loadImages,
        loadRootFolders, // Expose for manual trigger
        currentSource, // Expose for UI
        setCurrentSource,
        folders,
        setFolderTree,
        setImages
    };
}

// Helpers
function updateTreeNode(nodes: FolderNode[], path: string, updates: Partial<FolderNode>): FolderNode[] {
    return nodes.map(node => {
        if (node.path === path) return { ...node, ...updates };
        if (node.children) return { ...node, children: updateTreeNode(node.children, path, updates) };
        return node;
    });
}
function isImageFile(name: string): boolean {
    const ext = name.split('.').pop()?.toLowerCase() || '';
    return ['jpg', 'jpeg', 'png', 'gif', 'webp', 'heic', 'avif', 'jxl'].includes(ext);
}
function getFileExtension(name: string): string { return (name.split('.').pop() || '').toUpperCase(); }
