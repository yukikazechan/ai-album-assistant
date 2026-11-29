import { useState, useCallback } from 'react';
import { AListClient, createAListClient, getAListClient, clearAListClient } from '@/api/alistClient';
import { AListConfig, FolderNode, ImageAsset } from '@/api/types';
import { mockFolderTree, mockImages } from '@/api/mockData';
import { toast } from '@/hooks/use-toast';
import { saveAListConfig } from '@/api/configApi';

export function useAList() {
  const [isConnected, setIsConnected] = useState(false);
  const [isTesting, setIsTesting] = useState(false);
  // 初始化时使用 Mock 数据作为演示
  const [folderTree, setFolderTree] = useState<FolderNode[]>(mockFolderTree);
  const [images, setImages] = useState<ImageAsset[]>(mockImages);
  const [isLoadingTree, setIsLoadingTree] = useState(false);
  const [isLoadingImages, setIsLoadingImages] = useState(false);

  // 加载目录下的图片 (并解析 readme.md 获取元数据)
  const loadImages = useCallback(async (path: string) => {
    const client = getAListClient();
    if (!client) return;

    setIsLoadingImages(true);
    try {
      const items = await client.listDir(path);
      const imageItems = items.filter(item => !item.is_dir && isImageFile(item.name));

      // Phase 1: Optimistically set images without metadata
      const initialAssets: ImageAsset[] = imageItems.map((item) => {
        const asset: ImageAsset = {
          id: `${path}/${item.name}`,
          path: item.path,
          name: item.name,
          size: item.size,
          format: getFileExtension(item.name),
          modified: item.modified,
          thumbUrl: item.thumb || client.getThumbUrl(item.path),
          status: 'new', // Initially set as new
        };
        return asset;
      });

      setImages(initialAssets);
      setIsLoadingImages(false); // Optimistic finish

      // Phase 2: Async fetch readme.md and update metadata
      try {
        const readmePath = path === '/' ? '/readme.md' : `${path}/readme.md`;
        const readmeContent = await client.getFileContent(readmePath);

        if (readmeContent) {
          const { parseReadmeContent } = await import('@/utils/readmeParser');
          const metadataMap = parseReadmeContent(readmeContent);

          if (metadataMap.size > 0) {
            console.log('[useAList] Async loaded readme.md, updating metadata for', metadataMap.size, 'items');

            setImages(prevImages => {
              // Ensure we are updating the same path's images
              // Optimization: verify first image path matches or rely on closure
              return prevImages.map(img => {
                const metadata = metadataMap.get(img.name);
                if (metadata) {
                  return {
                    ...img,
                    status: 'labeled',
                    label: {
                      category: metadata.category,
                      album: metadata.subcategory || 'Uncategorized',
                      tags: metadata.tags,
                      caption: metadata.description,
                      confidence: metadata.confidence,
                    }
                  };
                }
                return img;
              });
            });
          }
        }
      } catch (readmeError) {
        console.warn('[useAList] Failed to load readme metadata (non-critical):', readmeError);
      }
    } catch (error) {
      const message = error instanceof Error ? error.message : '加载图片失败';
      toast({ title: '加载失败', description: message, variant: 'destructive' });
      setIsLoadingImages(false); // Ensure loading state is reset on error
    }
  }, []);

  // 加载根目录文件夹
  const loadRootFolders = useCallback(async (client?: AListClient) => {
    const alistClient = client || getAListClient();
    if (!alistClient) return;

    setIsLoadingTree(true);
    try {
      const items = await alistClient.listDir('/');
      const folders = items.filter(item => item.is_dir);

      // 构建初始树 - 移除 countImages 以避免并发请求过多导致 500
      const tree: FolderNode[] = folders.map((folder) => {
        return {
          name: folder.name,
          path: folder.path,
          // imageCount: 0, // 暂时移除或设为 undefined
          isLoaded: false,
          isExpanded: false,
        };
      });

      setFolderTree(tree);
    } catch (error) {
      const message = error instanceof Error ? error.message : '加载目录失败';
      toast({ title: '加载失败', description: message, variant: 'destructive' });
    } finally {
      setIsLoadingTree(false);
    }
  }, []);

  // 展开文件夹，加载子目录
  const expandFolder = useCallback(async (path: string): Promise<FolderNode[]> => {
    const client = getAListClient();
    if (!client) return [];

    try {
      const items = await client.listDir(path);
      const folders = items.filter(item => item.is_dir);

      // 移除 countImages
      const children: FolderNode[] = folders.map((folder) => {
        return {
          name: folder.name,
          path: folder.path,
          // imageCount: 0,
          isLoaded: false,
          isExpanded: false,
        };
      });

      // 更新树
      setFolderTree(prev => updateTreeNode(prev, path, { children, isLoaded: true, isExpanded: true }));

      return children;
    } catch (error) {
      console.error('展开文件夹失败:', error);
      return [];
    }
  }, []);

  // 展开并定位到指定路径
  const expandToPath = useCallback(async (path: string) => {
    console.log('[useAList] expandToPath called for:', path);
    const client = getAListClient();
    if (!client) {
      console.warn('[useAList] expandToPath: Client not ready');
      return false;
    }

    const parts = path.split('/').filter(p => p);
    let builtPath = '';

    // 逐级展开路径上的每一个文件夹
    for (let i = 0; i < parts.length; i++) {
      builtPath += '/' + parts[i];
      try {
        console.log('[useAList] Expanding:', builtPath);
        // 展开当前层级以加载下一层
        await expandFolder(builtPath);
      } catch (e) {
        console.warn(`Failed to expand path: ${builtPath}`, e);
      }
    }
    return true;
  }, [expandFolder]);

  // 断开连接，恢复 Mock 数据
  const disconnect = useCallback(() => {
    clearAListClient();
    setIsConnected(false);
    setFolderTree(mockFolderTree);
    setImages(mockImages);
    toast({ title: '已断开连接' });
  }, []);

  // 连接到 AList
  const connect = useCallback(async (config: AListConfig): Promise<boolean> => {
    setIsTesting(true);
    console.log('[useAList] 开始连接，配置:', {
      serverUrl: config.serverUrl,
      authType: config.authType,
      hasToken: !!config.token,
      hasPassword: !!config.password,
    });

    try {
      const client = createAListClient(config);
      let tokenToSave = config.token;

      // 如果是密码认证，先登录
      if (config.authType === 'password' && config.username && config.password) {
        console.log('[useAList] 使用密码登录...');
        const newToken = await client.login(config.username, config.password);
        console.log('[useAList] 登录成功，获取到 token:', newToken ? newToken.substring(0, 20) + '...' : 'null');
        tokenToSave = newToken; // 使用登录返回的 token
      } else if (config.authType === 'token' && config.token) {
        console.log('[useAList] 使用已有 token');
        client.setToken(config.token);
        tokenToSave = config.token;
      } else {
        console.log('[useAList] 没有认证信息');
      }

      // 测试连接
      console.log('[useAList] 测试连接...');
      const success = await client.testConnection();
      console.log('[useAList] 连接测试结果:', success);

      if (success) {
        setIsConnected(true);
        toast({ title: '连接成功', description: '已成功连接到 AList' });

        // 保存配置到后端
        const configToSave = {
          server: config.serverUrl,
          token: tokenToSave,
          username: config.username,
        };

        saveAListConfig(configToSave).then((saved) => {
          console.log('[useAList] 保存配置结果:', saved);
        });

        // 加载根目录
        await loadRootFolders(client);
        return true;
      } else {
        clearAListClient();
        toast({ title: '连接失败', description: '无法访问 AList', variant: 'destructive' });
        return false;
      }
    } catch (error) {
      clearAListClient();
      const message = error instanceof Error ? error.message : '连接失败';
      toast({ title: '连接失败', description: message, variant: 'destructive' });
      return false;
    } finally {
      setIsTesting(false);
    }
  }, [loadRootFolders]);

  return {
    isConnected,
    isTesting,
    isLoadingTree,
    isLoadingImages,
    folderTree,
    images,
    connect,
    disconnect,
    expandFolder,
    expandToPath,
    loadImages,
    setFolderTree,
  };
}

// 辅助函数：更新树节点
function updateTreeNode(
  nodes: FolderNode[],
  targetPath: string,
  updates: Partial<FolderNode>
): FolderNode[] {
  return nodes.map(node => {
    if (node.path === targetPath) {
      return { ...node, ...updates };
    }
    if (node.children) {
      return { ...node, children: updateTreeNode(node.children, targetPath, updates) };
    }
    return node;
  });
}

// 辅助函数：判断是否是图片文件
function isImageFile(name: string): boolean {
  const ext = name.split('.').pop()?.toLowerCase() || '';
  const imageExtensions = [
    'jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp', 'tiff', 'tif',
    'avif', 'jxl', 'heic', 'heif', 'svg', 'ico'
  ];
  return imageExtensions.includes(ext);
}

// 辅助函数：获取文件扩展名
function getFileExtension(name: string): string {
  return (name.split('.').pop() || '').toUpperCase();
}
