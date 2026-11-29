import { useState, useCallback, useEffect, useRef } from 'react';
import { getApiUrl } from '@/api/config';
import { Header } from '@/components/layout/Header';
import { FolderTree } from '@/components/folder/FolderTree';
import { ImageGrid } from '@/components/gallery/ImageGrid';
import { TagCloud } from '@/components/gallery/TagCloud';
import { AListConfig } from '@/components/config/AListConfig';
import { ModelConfig } from '@/components/config/ModelConfig';
import { ClassifySettings } from '@/components/config/ClassifySettings';
import { TaskControls } from '@/components/task/TaskControls';
import { ProgressPanel } from '@/components/task/ProgressPanel';
import { ImageViewer } from '@/components/viewer/ImageViewer';
import { MetadataEditor } from '@/components/viewer/MetadataEditor';
import { ScrollArea } from '@/components/ui/scroll-area';
import { useFileBrowser } from '@/hooks/useFileBrowser';
import { getAListClient } from '@/api/alistClient';
import { toast } from '@/hooks/use-toast';
import {
  loadSavedConfig,
  saveAListConfig,
  saveModelConfig,
  saveSettingsConfig,
  scanDirectories,
  startClassification,
  getTaskStatus,
  stopTask,
  pauseTask,
  resumeTask,
  getAllTasks,
  clearDatabase,
  // clearTask is NOT exported from backendApi
} from '@/api/backendApi';
import type { AListConfigPayload, ModelConfigPayload } from '@/api/backendApi'; // Import from source
import { AListConfig as AListConfigType, ImageAsset } from '@/api/types';
import type {
  ModelConfig as ModelConfigType,
  ClassifySettings as ClassifySettingsType,
  JobStatus,
} from '@/api/types';
import {
  ResizableHandle,
  ResizablePanel,
  ResizablePanelGroup,
} from "@/components/ui/resizable";
import { Search, ArrowUp, Trash2, Copy, FolderInput, PanelLeft, PanelRight, PanelLeftClose, PanelRightClose, RotateCw, Eye, EyeOff, Eraser } from 'lucide-react';
import { Input } from '@/components/ui/input';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";


export default function Index() {
  // Configured with dual mode browser
  const {
    isConnected,
    isTesting,
    isLoadingTree,
    isLoadingImages,
    folderTree,
    images: rawImages, // Rename original images
    connect,
    disconnect,
    expandFolder,
    loadImages,
    expandToPath,
    loadRootFolders,
    currentSource,
    setCurrentSource,
    folders,
    setImages
  } = useFileBrowser();



  // ... (rest of render) ...

  const [isLeftSidebarOpen, setIsLeftSidebarOpen] = useState(true);
  const [isRightSidebarOpen, setIsRightSidebarOpen] = useState(true);

  // Search State
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedTagsFilter, setSelectedTagsFilter] = useState<string[]>([]);  // Multi-tag filter
  const [searchResults, setSearchResults] = useState<ImageAsset[]>([]);
  const [isSearching, setIsSearching] = useState(false);
  const [searchPage, setSearchPage] = useState(1);
  const [searchPageSize, setSearchPageSize] = useState(25);
  const [searchTotal, setSearchTotal] = useState(0);

  // NSFW blur toggle (default: ON)
  const [blurNsfw, setBlurNsfw] = useState(true);

  // Image Viewer State
  const [viewerOpen, setViewerOpen] = useState(false);
  const [viewerIndex, setViewerIndex] = useState(0);
  const [viewerImages, setViewerImages] = useState<ImageAsset[]>([]);

  // AList 配置
  const [alistConfig, setAlistConfig] = useState<AListConfigType>({
    serverUrl: '',
    authType: 'token',
  });

  // 模型配置
  const [modelConfig, setModelConfig] = useState<ModelConfigType>({
    baseUrl: 'https://api.openai.com/v1',
    apiKey: '',
    model: 'gpt-4o',
  });

  // 分类设置
  const [classifySettings, setClassifySettings] = useState<ClassifySettingsType>({
    batchSize: 16,
    thumbSize: 768,
    outputAlbums: true,
    outputSidecar: false,
    albumsRoot: '/Albums',
  });

  // 任务状态
  const [jobStatus, setJobStatus] = useState<JobStatus>({
    status: 'idle',
    scanned: 0,
    thumbed: 0,
    labeled: 0,
    written: 0,
    failed: 0,
    total: 0,
  });
  const [currentTaskId, setCurrentTaskId] = useState<string | null>(null);







  const intervalRef = useRef<NodeJS.Timeout | number | null>(null);

  // 文件夹选择
  const [selectedPath, setSelectedPath] = useState<string>();
  const [checkedPaths, setCheckedPaths] = useState<Set<string>>(new Set());
  // Folder Selection for Operations (Ctrl+Click)
  const [selectedFolderPaths, setSelectedFolderPaths] = useState<Set<string>>(new Set());

  // Refresh Trigger
  const [refreshTrigger, setRefreshTrigger] = useState(0);

  // File Operations UI State
  const [deleteDialogOpen, setDeleteDialogOpen] = useState(false);
  const [moveCopyDialogOpen, setMoveCopyDialogOpen] = useState(false);
  const [moveCopyMode, setMoveCopyMode] = useState<'move' | 'copy'>('move');
  const [opDestination, setOpDestination] = useState<string>('');

  // Metadata Editing
  const [editDialogOpen, setEditDialogOpen] = useState(false);
  const [editingImage, setEditingImage] = useState<ImageAsset | null>(null);

  // Auto-Sync Logic
  const prevJobStatusRef = useRef<string>(jobStatus.status);

  const handleRefresh = useCallback(() => {
    if (selectedPath) {
      loadImages(selectedPath);
      // Sync sidebar counts (refresh tree nodes along the path)
      expandToPath(selectedPath);
    }
    setRefreshTrigger(prev => prev + 1);
    toast({ title: '已刷新', description: '文件列表和分类标签已更新' });
  }, [selectedPath, loadImages, expandToPath]);

  // Effect to monitor task completion for auto-refresh
  useEffect(() => {
    const prev = prevJobStatusRef.current;
    const current = jobStatus.status;

    // If task went from processing state to idle/completed, trigger refresh
    if ((prev === 'labeling' || prev === 'classifying' || prev === 'scanning') && current === 'idle') {
      console.log('[Index] Task completed, auto-refreshing UI');
      handleRefresh();
    }
    prevJobStatusRef.current = current;
  }, [jobStatus.status, handleRefresh]);

  // 图片选择
  const [selectedImageIds, setSelectedImageIds] = useState<Set<string>>(new Set());

  // Poll Task Status (for progress display during classification)
  const pollTaskStatus = useCallback(async (taskId: string) => {
    if (intervalRef.current) clearInterval(intervalRef.current as unknown as number);

    intervalRef.current = window.setInterval(async () => {
      const status = await getTaskStatus(taskId);
      if (status) {
        let mappedStatus: JobStatus['status'] = 'idle';
        if (status.status === 'running') {
          if (status.progress && status.progress.total > 0 && status.progress.total === status.progress.successful) {
            mappedStatus = 'writing';
          } else {
            mappedStatus = 'labeling';
          }
        } else if (status.status === 'paused') {
          mappedStatus = 'paused';
        } else if (status.status === 'error') {
          mappedStatus = 'error';
        } else if (status.status === 'completed') {
          mappedStatus = 'idle';
        }

        setJobStatus({
          status: mappedStatus,
          scanned: status.progress?.total || 0,
          thumbed: 0,
          labeled: status.progress?.successful || 0,
          written: status.progress?.successful || 0,
          failed: status.progress?.failed || 0,
          total: status.progress?.total || 0,
          eta: status.estimatedTimeRemaining,
          error: status.error
        });

        if (status.status === 'completed' || status.status === 'error' || status.status === 'idle') {
          if (intervalRef.current) {
            clearInterval(intervalRef.current as unknown as number);
            intervalRef.current = null;

            if (status.status === 'completed' || status.status === 'error') {
              toast({
                title: status.status === 'completed' ? '任务完成' : '任务出错',
                description: `成功: ${status.progress?.successful || 0}, 失败: ${status.progress?.failed || 0}`
              });

              // 自动刷新逻辑 / Auto Refresh Logic
              // 1. 刷新根目录（更新侧边栏根计数量）
              loadRootFolders();

              // 2. 刷新当前路径（更新当前展开的文件夹树和图片）
              if (selectedPath) {
                // expandToPath 会重新加载沿途节点，更新计数
                expandToPath(selectedPath);
                loadImages(selectedPath);
              }
            }
          }
        }
      }
    }, 2000);
  }, [selectedPath, loadImages, expandToPath, loadRootFolders]);

  // Images now come directly from useAList with labels attached from readme.md
  const images = rawImages;

  // Refactored Search Function (Supports Tags + Text)
  const doSearch = useCallback(async (q: string, page: number, size: number, tags: string[]) => {
    setIsSearching(true);
    try {
      const basePathParam = selectedPath ? `&basePath=${encodeURIComponent(selectedPath)}` : '';
      const tagsParam = tags.length > 0 ? `&tags=${encodeURIComponent(tags.join(','))}` : '';

      const url = getApiUrl(`/api/results/search?q=${encodeURIComponent(q)}&page=${page}&limit=${size}${basePathParam}${tagsParam}`);

      const res = await fetch(url);
      const data = await res.json();

      if (data.success && data.data) {
        setSearchTotal(data.data.total || 0);
        interface ApiResultClassification {
          category?: string;
          subcategory?: string;
          tags?: string[];
          description?: string;
          confidence?: number;
        }
        interface ApiResult {
          id: string;
          imagePath: string;
          thumbUrl?: string;
          status?: string;
          processedAt?: string;
          classification?: ApiResultClassification;
          size?: number;
        }

        const mapped: ImageAsset[] = (data.data.results as ApiResult[])
          .filter((r) => {
            if (currentSource === 'local') {
              const isWindowsPath = /^[a-zA-Z]:/.test(r.imagePath);
              return isWindowsPath;
            }
            return true;
          })
          .map((r) => ({
            id: r.id,
            name: r.imagePath.split('/').pop() || r.imagePath,
            path: r.imagePath,
            thumbUrl: r.thumbUrl || (currentSource === 'local'
              ? getApiUrl(`/api/local/file?path=${encodeURIComponent(r.imagePath)}&thumb=true&size=300`)
              : `${alistConfig.serverUrl.replace(/\/+$/, '')}/d${r.imagePath}?type=thumb`),
            status: (['new', 'labeled', 'skipped', 'thumbed', 'error', 'written'].includes(r.status || '') ? r.status : 'labeled') as ImageAsset['status'],
            format: (r.imagePath.split('.').pop() || 'jpg').toUpperCase(),
            size: r.size || 0,
            modified: r.processedAt || new Date().toISOString(),
            label: {
              category: r.classification?.category || '',
              subcategory: r.classification?.subcategory || '',
              album: r.classification?.subcategory || 'Uncategorized',
              tags: r.classification?.tags || [],
              description: r.classification?.description || '',
              caption: r.classification?.description || '',
              confidence: r.classification?.confidence || 0
            }
          }));
        setSearchResults(mapped);
      }
    } catch (e) {
      console.error(e);
      toast({ title: '搜索失败', description: String(e), variant: 'destructive' });
    } finally {
      setIsSearching(false);
    }
  }, [selectedPath, currentSource, alistConfig.serverUrl]);

  // Effect: Trigger search when TAGS change
  // This unifies single/multi select interaction
  useEffect(() => {
    // Only search if there are tags or text, or explicitly clear results
    doSearch(searchQuery, searchPage, searchPageSize, selectedTagsFilter);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedTagsFilter, searchPage, searchPageSize]);

  // Handle Search Input Enter
  const handleSearchInput = (val: string) => {
    setSearchQuery(val);
    setSearchPage(1);
    doSearch(val, 1, searchPageSize, selectedTagsFilter);
  };

  // Backwards compatibility / Manual trigger adapter if needed
  const handleSearch = (q: string) => handleSearchInput(q);



  // Image Viewer Handler
  const handleViewImage = useCallback((image: ImageAsset, imageList: ImageAsset[]) => {
    const index = imageList.findIndex((img) => img.id === image.id);
    setViewerImages(imageList);
    setViewerIndex(index >= 0 ? index : 0);
    setViewerOpen(true);
  }, []);

  const handleViewerPrev = useCallback(() => {
    setViewerIndex((i) => Math.max(0, i - 1));
  }, []);

  const handleViewerNext = useCallback(() => {
    setViewerIndex((i) => Math.min(viewerImages.length - 1, i + 1));
  }, [viewerImages.length]);

  const currentViewerImage = viewerImages[viewerIndex];

  // Navigate to parent directory
  const handleGoUp = useCallback(() => {
    if (!selectedPath) return;
    // Normalize path separators
    const normalized = selectedPath.replace(/\\/g, '/');
    // Remove trailing slash if any
    const trimmed = normalized.endsWith('/') ? normalized.slice(0, -1) : normalized;
    // Find last slash
    const lastSlash = trimmed.lastIndexOf('/');
    if (lastSlash <= 0) {
      // Already at root like "D:" or "/"
      return;
    }
    // Check if it's a drive root like "D:/"
    if (lastSlash === 2 && trimmed[1] === ':') {
      // Go to drive root
      const parentPath = trimmed.slice(0, 3); // "D:/"
      const finalPath = parentPath.endsWith('/') ? parentPath : parentPath + '/';
      expandToPath(finalPath);
      setSelectedPath(finalPath);
      loadImages(finalPath);
    } else {
      const parentPath = trimmed.slice(0, lastSlash);
      expandToPath(parentPath);
      setSelectedPath(parentPath);
      loadImages(parentPath);
    }
  }, [selectedPath, expandToPath, loadImages]);

  // =============== 页面加载时恢复配置并自动连接 ===============
  const hasAutoConnected = useRef(false);
  const pendingPathRef = useRef<string | null>(null);
  const modelConfigSaveTimeout = useRef<NodeJS.Timeout | null>(null);

  useEffect(() => {
    if (hasAutoConnected.current) return;

    loadSavedConfig().then(async (config) => {
      if (config) {
        console.log('[Index] Loaded config:', config);

        // ===== 1. 恢复分类参数 (独立于 alist) =====
        if (config.settings) {
          console.log('[Index] Restoring settings:', config.settings);
          setClassifySettings({
            batchSize: config.settings.batchSize ?? 64,
            thumbSize: config.settings.thumbSize ?? 768,
            outputAlbums: config.settings.outputAlbums ?? true,
            outputSidecar: config.settings.outputSidecar ?? false,
            albumsRoot: config.settings.albumsRoot ?? '/Albums',
            lastSelectedPath: config.settings.lastSelectedPath,
            skipProcessed: config.settings.skipProcessed ?? true,
            customPrompt: config.settings.customPrompt,
            subcategoryDepth: config.settings.subcategoryDepth ?? 1,
            concurrency: config.settings.concurrency ?? 3,
            copyConcurrency: config.settings.copyConcurrency ?? 5,
            generateReadme: config.settings.generateReadme ?? false,
            language: config.settings.language ?? 'Chinese',
            nsfwThreshold: config.settings.nsfwThreshold ?? 0.7,
            fastMode: config.settings.fastMode ?? false,
            categories: config.settings.categories,
            subcategoryHints: config.settings.subcategoryHints,
            tagHints: config.settings.tagHints,
          });

          // Store path for restoration
          if (config.settings.lastSelectedPath) {
            pendingPathRef.current = config.settings.lastSelectedPath;
          }
        }

        // ===== 2. 恢复 AI 模型配置 (独立于 alist) =====
        if (config.ai) {
          console.log('[Index] Restoring AI config:', config.ai);
          setModelConfig({
            baseUrl: config.ai.baseUrl,
            apiKey: config.ai.apiKey,
            model: config.ai.model,
            provider: (config.ai.provider as ModelConfigType['provider']) || 'openai',
            customHeaders: config.ai.customHeaders,
          });
        } else if (config.model) {
          // Legacy format
          setModelConfig({
            baseUrl: config.model.baseUrl,
            apiKey: config.model.apiKey,
            model: config.model.modelName,
          });
        }

        // ===== 3. 恢复 AList 配置 =====
        if (config.alist) {
          const restoredAlistConfig = {
            serverUrl: config.alist.server || '',
            authType: (config.alist.token ? 'token' : 'password') as 'token' | 'password',
            token: config.alist.token,
            username: config.alist.username,
            password: config.alist.password,
            source: (config.settings?.sourceMode || 'alist') as 'alist' | 'local',
          };
          setAlistConfig(restoredAlistConfig);

          // Check saved sourceMode FIRST before deciding which connection to make
          const savedSourceMode = config.settings?.sourceMode;

          if (savedSourceMode === 'local') {
            // Local mode - don't auto-connect AList
            console.log('[Index] Restoring to LOCAL mode');
            hasAutoConnected.current = true;
            setCurrentSource('local');
            toast({
              title: '已恢复本地模式',
              description: '正在加载本地文件...'
            });
          } else if (config.alist.token && config.alist.server) {
            // AList mode with valid credentials
            hasAutoConnected.current = true;
            setCurrentSource('alist');
            toast({
              title: '正在自动连接 AList...',
              description: `服务器: ${config.alist.server}`
            });
            connect(restoredAlistConfig);
          } else {
            toast({
              title: '已恢复配置',
              description: '请点击测试连接'
            });
          }
        } else {
          // No alist config - check if we should be in local mode
          const savedSourceMode = config.settings?.sourceMode;
          if (savedSourceMode === 'local') {
            console.log('[Index] Restoring to LOCAL mode (no alist config)');
            hasAutoConnected.current = true;
            setCurrentSource('local');
            toast({
              title: '已恢复本地模式',
              description: '正在加载本地文件...'
            });
          }
        }
      }

      // Check for active tasks to resume
      const tasks = await getAllTasks();
      if (tasks && tasks.length > 0) {
        // Find most recent active task
        const activeTask = tasks.find(t =>
          t.status === 'running' || t.status === 'paused' || t.status === 'scanning'
        );

        if (activeTask) {
          setCurrentTaskId(activeTask.taskId);
          pollTaskStatus(activeTask.taskId);

          // Restore job status display
          const mappedStatus: JobStatus['status'] =
            activeTask.status === 'running' ? 'labeling' :
              activeTask.status === 'paused' ? 'paused' :
                activeTask.status === 'error' ? 'error' : 'idle';

          setJobStatus(prev => ({
            ...prev,
            status: mappedStatus,
            scanned: activeTask.progress?.total || 0,
            labeled: activeTask.progress?.successful || 0,
            failed: activeTask.progress?.failed || 0,
            total: activeTask.progress?.total || 0,
            eta: activeTask.estimatedTimeRemaining,
            error: activeTask.error
          }));
        }
      }
    }); // End loadSavedConfig
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Effect to handle delayed path restoration
  useEffect(() => {
    if (pendingPathRef.current && expandToPath) {
      const path = pendingPathRef.current;

      // Conditions to proceed:
      // 1. If local mode: just go (local client is sync/fast init)
      // 2. If alist mode: need isConnected

      if (currentSource === 'local') {
        console.log('[Index] Restoring LOCAL path:', path);
        expandToPath(path).then((res) => {
          if (res) {
            setSelectedPath(path);
            loadImages(path);
            pendingPathRef.current = null; // Clear after success
          }
        });
      } else if (currentSource === 'alist' && isConnected) {
        console.log('[Index] Restoring ALIST path:', path);
        expandToPath(path).then((res) => {
          if (res) {
            setSelectedPath(path);
            loadImages(path);
            pendingPathRef.current = null; // Clear after success
          }
        });
      }
    }
  }, [currentSource, isConnected, expandToPath, loadImages]);


  // =============== 分类参数变化时保存 ===============
  const handleModelConfigChange = useCallback((newConfig: ModelConfigType) => {
    setModelConfig(newConfig);
    // Save immediately (no debounce) to prevent data loss on WebView exit
    console.log('[Index] Saving AI config immediately:', newConfig);
    saveModelConfig(newConfig).then(success => {
      console.log('[Index] AI config save result:', success);
    });
  }, []);

  const handleSettingsChange = useCallback((settings: ClassifySettingsType) => {
    setClassifySettings(settings);
    // 保存到后端 (保存所有字段)
    saveSettingsConfig({
      batchSize: settings.batchSize,
      thumbSize: settings.thumbSize,
      outputAlbums: settings.outputAlbums,
      outputSidecar: settings.outputSidecar,
      albumsRoot: settings.albumsRoot,
      lastSelectedPath: settings.lastSelectedPath,
      skipProcessed: settings.skipProcessed,
      concurrency: settings.concurrency,
      copyConcurrency: settings.copyConcurrency,
      customPrompt: settings.customPrompt,
      subcategoryDepth: settings.subcategoryDepth,
      generateReadme: settings.generateReadme,
      fastMode: settings.fastMode,
      language: settings.language,
      sourceMode: currentSource,
      nsfwThreshold: settings.nsfwThreshold,
      categories: settings.categories,
      subcategoryHints: settings.subcategoryHints,
      tagHints: settings.tagHints,
    });
  }, [currentSource]);

  // =============== 连接成功后（useAList 已自动保存配置）===============
  const handleTestConnection = useCallback(async () => {
    await connect(alistConfig);
    // 注意：不要在这里重复保存，useAList.connect() 已经处理了保存
  }, [alistConfig, connect]);

  // 选择文件夹时加载图片
  const handleSelectPath = useCallback((path: string) => {
    console.log('[Index] Path selected:', path);
    setSelectedPath(path);
    loadImages(path);
    // Sync Tree
    expandToPath(path);

    // Clear selections
    setSelectedImageIds(new Set());
    setSelectedFolderPaths(new Set());
    // 保存最后选择的路经
    handleSettingsChange({ ...classifySettings, lastSelectedPath: path });
  }, [loadImages, handleSettingsChange, classifySettings, expandToPath]);

  // 文件夹勾选
  const handleCheckPath = useCallback((path: string, checked: boolean) => {
    setCheckedPaths((prev) => {
      const next = new Set(prev);
      if (checked) {
        next.add(path);
      } else {
        next.delete(path);
      }
      return next;
    });
  }, []);

  // 图片选择
  const handleSelectImage = useCallback((id: string, additive: boolean) => {
    setSelectedImageIds((prev) => {
      if (additive) {
        const next = new Set(prev);
        if (next.has(id)) {
          next.delete(id);
        } else {
          next.add(id);
        }
        return next;
      }
      // Single select mode
      // If clicking the only selected item again, deselect it (toggle off)
      if (prev.has(id) && prev.size === 1) {
        return new Set();
      }
      return new Set([id]);
    });
  }, []);

  // 文件夹选择 (操作用)
  const handleSelectFolder = useCallback((path: string, additive: boolean) => {
    setSelectedFolderPaths((prev) => {
      if (additive) {
        const next = new Set(prev);
        if (next.has(path)) {
          next.delete(path);
        } else {
          next.add(path);
        }
        return next;
      }
      // Single toggle
      if (prev.has(path) && prev.size === 1) {
        return new Set();
      }
      return new Set([path]);
    });
  }, []);

  // Handle Edit Metadata
  const handleEditImage = useCallback((image: ImageAsset) => {
    setEditingImage(image);
    setEditDialogOpen(true);
  }, []);



  // =============== 真实的任务控制 ===============
  const handleScan = useCallback(async () => {
    // 优先使用勾选的文件夹，如果没有则使用当前选中的文件夹
    const pathsToScan = checkedPaths.size > 0
      ? Array.from(checkedPaths)
      : selectedPath ? [selectedPath] : [];

    if (pathsToScan.length === 0) {
      toast({ title: '请先选择文件夹', variant: 'destructive' });
      return;
    }

    // 从 AListClient 获取当前 token
    const client = getAListClient();
    const currentToken = client?.getToken() || alistConfig.token;

    const alistPayload: AListConfigPayload = {
      server: alistConfig.serverUrl,
      token: currentToken,
      username: alistConfig.username,
      password: alistConfig.password,
      source: alistConfig.source,
    };

    setJobStatus(prev => ({ ...prev, status: 'scanning' }));

    const result = await scanDirectories({
      alist: alistPayload,
      paths: pathsToScan,
    });

    if (result) {
      setCurrentTaskId(result.taskId);
      setJobStatus(prev => ({
        ...prev,
        status: 'idle',
        scanned: result.progress?.total || 0,
        total: result.progress?.total || 0,
      }));
      toast({
        title: '扫描完成',
        description: `发现 ${result.progress?.total || 0} 张图片`
      });
    } else {
      setJobStatus(prev => ({ ...prev, status: 'idle' }));
      toast({ title: '扫描失败', variant: 'destructive' });
    }
  }, [checkedPaths, selectedPath, alistConfig]);

  const handleStart = useCallback(async () => {
    // 优先使用勾选的文件夹，如果没有则使用当前选中的文件夹
    const pathsToProcess = checkedPaths.size > 0
      ? Array.from(checkedPaths)
      : selectedPath ? [selectedPath] : [];

    if (pathsToProcess.length === 0) {
      toast({ title: '请先选择文件夹', variant: 'destructive' });
      return;
    }

    if (!modelConfig.apiKey) {
      toast({ title: '请先填写模型 API Key', variant: 'destructive' });
      return;
    }

    // 从 AListClient 获取当前 token（处理密码登录后 token 保存的情况）
    const client = getAListClient();
    const currentToken = client?.getToken() || alistConfig.token;

    const alistPayload: AListConfigPayload = {
      server: alistConfig.serverUrl,
      token: currentToken,
      username: alistConfig.username,
      password: alistConfig.password,
      source: alistConfig.source,
    };

    const modelPayload: ModelConfigPayload = {
      baseUrl: modelConfig.baseUrl,
      apiKey: modelConfig.apiKey,
      model: modelConfig.model,
      provider: modelConfig.provider || 'openai',
      customHeaders: modelConfig.customHeaders,
    };

    // 保存模型配置
    saveModelConfig(modelPayload);

    setJobStatus(prev => ({ ...prev, status: 'labeling' }));

    const result = await startClassification({
      alist: alistPayload,
      model: modelPayload,
      settings: {
        ...classifySettings,
        outputMode: 'json',
      },
      paths: pathsToProcess,
      taskMode: classifySettings.taskMode || 'full',  // 任务模式
    });

    if (result) {
      setCurrentTaskId(result.taskId);
      // 开始轮询任务状态
      pollTaskStatus(result.taskId);
    } else {
      setJobStatus(prev => ({ ...prev, status: 'idle' }));
      toast({ title: '启动任务失败', variant: 'destructive' });
    }
  }, [checkedPaths, selectedPath, alistConfig, modelConfig, classifySettings, pollTaskStatus]);

  const handlePause = useCallback(async () => {
    if (currentTaskId) {
      const success = await pauseTask(currentTaskId);
      if (success) {
        setJobStatus((prev) => ({ ...prev, status: 'paused' }));
        if (intervalRef.current) {
          clearInterval(intervalRef.current);
        }
      }
    }
  }, [currentTaskId]);

  const handleResume = useCallback(async () => {
    if (currentTaskId) {
      const success = await resumeTask(currentTaskId);
      if (success) {
        setJobStatus((prev) => ({ ...prev, status: 'labeling' }));
        pollTaskStatus(currentTaskId);
      }
    }
  }, [currentTaskId, pollTaskStatus]);

  const handleStop = useCallback(async () => {
    if (currentTaskId) {
      await stopTask(currentTaskId);
    }
    if (intervalRef.current) {
      clearInterval(intervalRef.current);
    }
    setJobStatus((prev) => ({ ...prev, status: 'stopped' }));
  }, [currentTaskId]);

  const handleClearDatabase = useCallback(async () => {
    if (!confirm('确定要清除所有任务和分类数据吗？此操作不可恢复！')) {
      return;
    }
    const result = await clearDatabase();
    if (result.success) {
      toast({ title: '数据库已清除', description: result.message });
      setJobStatus({ status: 'idle', scanned: 0, thumbed: 0, labeled: 0, total: 0, written: 0, failed: 0 });
      setCurrentTaskId(null);
    } else {
      toast({ title: '清除失败', description: result.message, variant: 'destructive' });
    }
  }, []);

  return (
    <div className="h-screen flex flex-col bg-background">
      <Header isConnected={isConnected} />

      <ResizablePanelGroup direction="horizontal" className="flex-1 overflow-hidden">
        {/* 左栏：文件夹树 */}
        {isLeftSidebarOpen && (
          <ResizablePanel id="left-panel" order={1} defaultSize={20} minSize={10} className="border-r bg-card flex flex-col">
            <div className="p-3 border-b">
              <h2 className="text-sm font-medium text-foreground">文件夹</h2>
            </div>
            <ScrollArea className="flex-1">
              <FolderTree
                nodes={folderTree}
                selectedPath={selectedPath}
                onSelectPath={handleSelectPath}
                onCheckPath={handleCheckPath}
                onExpandPath={expandFolder}
                checkedPaths={checkedPaths}
                isLoading={isLoadingTree}
              />
            </ScrollArea>
            {checkedPaths.size > 0 && (
              <div className="p-3 border-t text-xs text-muted-foreground">
                已选择 {checkedPaths.size} 个文件夹
              </div>
            )}
          </ResizablePanel>
        )}
        {isLeftSidebarOpen && <ResizableHandle withHandle />}

        {/* 中栏：图片网格 */}
        <ResizablePanel id="main-panel" order={2} defaultSize={60} className="flex flex-col min-w-[400px]">
          <div className="p-3 border-b flex items-center gap-2 bg-card">
            <Button variant="ghost" size="icon" onClick={() => setIsLeftSidebarOpen(!isLeftSidebarOpen)} title={isLeftSidebarOpen ? "隐藏侧边栏" : "显示侧边栏"}>
              {isLeftSidebarOpen ? <PanelLeftClose className="h-4 w-4" /> : <PanelLeft className="h-4 w-4" />}
            </Button>
            {/* Back button */}
            <Button
              variant="ghost"
              size="icon"
              className="h-8 w-8 shrink-0"
              onClick={handleGoUp}
              disabled={!selectedPath || selectedPath.replace(/[/\\]/g, '').length <= 2}
              title="返回上一级 (Backspace)"
            >
              <ArrowUp className="h-4 w-4" />
            </Button>

            {/* Refresh Button */}
            <Button
              variant="ghost"
              size="icon"
              className="h-8 w-8 shrink-0 text-muted-foreground hover:text-foreground"
              onClick={handleRefresh}
              title="刷新 (同步状态)"
            >
              <RotateCw className="h-4 w-4" />
            </Button>

            {/* Path breadcrumb display */}
            <div className="flex-1 flex items-center gap-1 overflow-hidden">
              {selectedPath ? (
                <div className="flex items-center gap-1 text-sm overflow-x-auto scrollbar-none">
                  {selectedPath.replace(/\\/g, '/').split('/').filter(Boolean).map((segment, idx, arr) => (
                    <span key={idx} className="flex items-center shrink-0">
                      <button
                        className="hover:text-primary hover:underline px-1 py-0.5 rounded"
                        onClick={() => {
                          const pathParts = selectedPath.replace(/\\/g, '/').split('/').filter(Boolean);
                          const newPath = pathParts.slice(0, idx + 1).join('/');
                          let fullPath = selectedPath.startsWith('/') ? '/' + newPath : newPath;
                          if (fullPath.length === 2 && fullPath.endsWith(':')) {
                            fullPath += '/';
                          }
                          expandToPath(fullPath);
                          setSelectedPath(fullPath);
                          loadImages(fullPath);
                        }}
                      >
                        {segment}
                      </button>
                      {idx < arr.length - 1 && <span className="text-muted-foreground mx-0.5">/</span>}
                    </span>
                  ))}
                </div>
              ) : (
                <span className="text-muted-foreground text-sm">选择一个文件夹</span>
              )}
            </div>

            {/* Selected count and actions */}
            {(selectedImageIds.size > 0 || selectedFolderPaths.size > 0) && (
              <div className="flex items-center gap-2 shrink-0">
                <span className="text-xs text-muted-foreground whitespace-nowrap">
                  已选择 {selectedImageIds.size + selectedFolderPaths.size} 项
                </span>
                <Button
                  variant="ghost"
                  size="icon"
                  className="h-7 w-7 text-destructive hover:text-destructive hover:bg-destructive/10"
                  title="删除选中图片"
                  onClick={() => setDeleteDialogOpen(true)}
                >
                  <Trash2 className="h-4 w-4" />
                </Button>
                <Button
                  variant="ghost"
                  size="icon"
                  className="h-7 w-7"
                  title="移动到..."
                  onClick={() => {
                    setMoveCopyMode('move');
                    setOpDestination(selectedPath || ''); // Default to current
                    setMoveCopyDialogOpen(true);
                  }}
                >
                  <FolderInput className="h-4 w-4" />
                </Button>
                <Button
                  variant="ghost"
                  size="icon"
                  className="h-7 w-7"
                  title="复制到..."
                  onClick={() => {
                    setMoveCopyMode('copy');
                    setOpDestination(selectedPath || '');
                    setMoveCopyDialogOpen(true);
                  }}
                >
                  <Copy className="h-4 w-4" />
                </Button>
                <Button
                  variant="ghost"
                  size="icon"
                  className="h-7 w-7 text-orange-500 hover:text-orange-600"
                  title="清理当前文件夹分类数据"
                  onClick={async () => {
                    if (!selectedPath) return;
                    if (window.confirm(`确定要清除「${selectedPath.split('/').pop()}」文件夹的所有分类数据吗？\n（这不会删除文件，只清理数据库记录）`)) {
                      const { clearFolderData } = await import('@/api/backendApi');
                      const result = await clearFolderData(selectedPath);
                      if (result.success) {
                        toast({ title: '清理成功', description: `已清除 ${result.deleted || 0} 条记录` });
                        loadImages(selectedPath);
                      } else {
                        toast({ title: '清理失败', variant: 'destructive' });
                      }
                    }
                  }}
                >
                  <Eraser className="h-4 w-4" />
                </Button>
              </div>
            )}
            <Button variant="ghost" size="icon" className="ml-auto" onClick={() => setIsRightSidebarOpen(!isRightSidebarOpen)} title={isRightSidebarOpen ? "隐藏配置栏" : "显示配置栏"}>
              {isRightSidebarOpen ? <PanelRightClose className="h-4 w-4" /> : <PanelRight className="h-4 w-4" />}
            </Button>
          </div>
          {/* Tag Cloud */}
          {selectedPath && (
            <div className="px-4 py-2 border-b">
              <TagCloud
                basePath={selectedPath}
                selectedTags={selectedTagsFilter}
                onTagSelect={(tag, additive) => {
                  // UNIFIED LOGIC: Always update filter
                  if (selectedTagsFilter.includes(tag)) {
                    setSelectedTagsFilter(prev => prev.filter(t => t !== tag));
                  } else {
                    if (additive) {
                      setSelectedTagsFilter(prev => [...prev, tag]);
                    } else {
                      // Single click: Exclusive select
                      setSelectedTagsFilter([tag]);
                    }
                  }
                  setSearchPage(1);
                }}
                onClearTags={() => {
                  setSelectedTagsFilter([]);
                  setSearchPage(1);
                }}
                refreshTrigger={refreshTrigger}
              />
            </div>
          )}

          {/* Search Header */}
          <div className="flex items-center space-x-2 my-2 mx-4 bg-background/95 backdrop-blur supports-[backdrop-filter]:bg-background/60 p-2 rounded-lg border">
            <Search className="h-4 w-4 text-muted-foreground shrink-0" />
            <Input
              placeholder={selectedPath ? `在 ${selectedPath.split('/').pop() || selectedPath} 中搜索...` : '搜索标签、分类、描述...'}
              className="h-8 text-sm border-none shadow-none focus-visible:ring-0"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  handleSearchInput((e.target as HTMLInputElement).value);
                }
              }}
            />
            {searchQuery && (
              <Button variant="ghost" size="sm" onClick={() => handleSearchInput('')} className="h-6 px-2">
                清除
              </Button>
            )}
            {/* NSFW Blur Toggle */}
            <Button
              variant={blurNsfw ? "default" : "ghost"}
              size="sm"
              onClick={() => setBlurNsfw(!blurNsfw)}
              className="h-7 px-2 shrink-0"
              title={blurNsfw ? "点击显示所有 NSFW 内容" : "点击模糊 NSFW 内容"}
            >
              {blurNsfw ? <EyeOff className="h-4 w-4 mr-1" /> : <Eye className="h-4 w-4 mr-1" />}
              <span className="text-xs">{blurNsfw ? "NSFW 已模糊" : "NSFW 可见"}</span>
            </Button>
          </div>

          <div className="flex-1 flex flex-col overflow-hidden">
            {(searchQuery || selectedTagsFilter.length > 0) ? (
              <div className="flex-1 flex flex-col overflow-hidden px-4 py-4">
                <div className="flex-none mb-4">
                  <div className="flex items-center justify-between flex-wrap gap-2">
                    <h3 className="text-lg font-semibold">
                      搜索:
                      {searchQuery && <span className="mx-1">"{searchQuery}"</span>}
                      {selectedTagsFilter.length > 0 && <span className="text-sm font-normal text-muted-foreground ml-2">[{selectedTagsFilter.join(', ')}]</span>}
                    </h3>
                    <div className="flex items-center gap-3">
                      <span className="text-sm text-muted-foreground">{searchTotal} 个结果</span>
                      <select
                        value={searchPageSize}
                        onChange={(e) => {
                          const newSize = Number(e.target.value);
                          setSearchPageSize(newSize);
                          doSearch(searchQuery, 1, newSize, selectedTagsFilter);
                        }}
                        className="h-8 px-2 text-sm border rounded bg-background"
                      >
                        <option value={10}>10/页</option>
                        <option value={25}>25/页</option>
                        <option value={50}>50/页</option>
                      </select>
                    </div>
                  </div>
                </div>

                {isSearching ? (
                  <div className="flex-1 flex items-center justify-center text-muted-foreground">搜索中...</div>
                ) : (
                  <>
                    <ImageGrid
                      images={searchResults}
                      onSelect={handleSelectImage}
                      selectedIds={selectedImageIds}
                      onView={(img) => handleViewImage(img, searchResults)}
                      globalBlurNsfw={blurNsfw}
                      nsfwThreshold={classifySettings.nsfwThreshold ?? 0.7}
                    />
                    {/* Pagination */}
                    {searchTotal > searchPageSize && (
                      <div className="flex-none flex items-center justify-center gap-2 pt-4">
                        <Button
                          variant="outline"
                          size="sm"
                          disabled={searchPage <= 1}
                          onClick={() => doSearch(searchQuery, searchPage - 1, searchPageSize, selectedTagsFilter)}
                        >
                          上一页
                        </Button>
                        <span className="text-sm text-muted-foreground">
                          第 {searchPage} / {Math.ceil(searchTotal / searchPageSize)} 页
                        </span>
                        <Button
                          variant="outline"
                          size="sm"
                          disabled={searchPage >= Math.ceil(searchTotal / searchPageSize)}
                          onClick={() => doSearch(searchQuery, searchPage + 1, searchPageSize, selectedTagsFilter)}
                        >
                          下一页
                        </Button>
                      </div>
                    )}
                  </>
                )}
              </div>
            ) : (
              <ImageGrid
                images={images}
                folders={folders}
                selectedIds={selectedImageIds}
                onSelect={handleSelectImage}
                selectedFolderPaths={selectedFolderPaths}
                onSelectFolder={handleSelectFolder}
                onView={(img) => handleViewImage(img, images)}
                onNavigateFolder={handleSelectPath}
                isLoading={jobStatus.status === 'scanning'}
                globalBlurNsfw={blurNsfw}
                nsfwThreshold={classifySettings.nsfwThreshold ?? 0.7}
              />
            )}
          </div>
        </ResizablePanel>
        {isRightSidebarOpen && <ResizableHandle withHandle />}

        {/* 右栏：配置与任务 */}
        {isRightSidebarOpen && (
          <ResizablePanel id="right-panel" order={3} defaultSize={20} minSize={10} className="border-l bg-card flex flex-col">
            <div className="p-3 border-b">
              <h2 className="text-sm font-medium text-foreground">配置</h2>
            </div>
            <ScrollArea className="flex-1 p-3">
              <div className="space-y-4">
                <AListConfig
                  config={alistConfig}
                  onChange={(newConfig) => {
                    setAlistConfig(newConfig);
                    // Sync source mode change to file browser
                    if (newConfig.source && newConfig.source !== currentSource) {
                      console.log('[Index] Source mode changed to:', newConfig.source);
                      setCurrentSource(newConfig.source as 'alist' | 'local');
                      // Reset images and search state to prevent showing stale data
                      setImages([]);
                      setSearchResults([]);
                      setSearchQuery('');
                      setSelectedTagsFilter([]);
                      // Reload folder tree for new source
                      loadRootFolders();
                    }
                  }}
                  onTest={handleTestConnection}
                  isConnected={isConnected}
                  isTesting={isTesting}
                />
                <ModelConfig
                  config={modelConfig}
                  onChange={handleModelConfigChange}
                />
                <ClassifySettings
                  settings={classifySettings}
                  onChange={handleSettingsChange}
                  onSave={() => {
                    saveSettingsConfig({
                      batchSize: classifySettings.batchSize,
                      thumbSize: classifySettings.thumbSize,
                      outputAlbums: classifySettings.outputAlbums,
                      outputSidecar: classifySettings.outputSidecar,
                      albumsRoot: classifySettings.albumsRoot,
                      lastSelectedPath: classifySettings.lastSelectedPath,
                      skipProcessed: classifySettings.skipProcessed,
                      customPrompt: classifySettings.customPrompt,
                      subcategoryDepth: classifySettings.subcategoryDepth,
                      concurrency: classifySettings.concurrency,
                      copyConcurrency: classifySettings.copyConcurrency,
                      generateReadme: classifySettings.generateReadme,
                      language: classifySettings.language,
                      sourceMode: currentSource,
                    }).then(success => {
                      if (success) {
                        toast({ title: '设置已保存' });
                      } else {
                        toast({ title: '保存失败', variant: 'destructive' });
                      }
                    });
                  }}
                />
                <TaskControls
                  status={jobStatus}
                  onScan={handleScan}
                  onStart={handleStart}
                  onPause={handlePause}
                  onResume={handleResume}
                  onStop={handleStop}
                  onClearDatabase={handleClearDatabase}
                />
                <ProgressPanel status={jobStatus} />
              </div>
            </ScrollArea>
          </ResizablePanel>
        )}
      </ResizablePanelGroup>

      {/* Image Viewer Modal */}
      <ImageViewer
        isOpen={viewerOpen}
        onClose={() => setViewerOpen(false)}
        imageSrc={currentViewerImage ? (
          currentSource === 'local'
            ? getApiUrl(`/api/local/file?path=${encodeURIComponent(currentViewerImage.path)}`)
            : `${alistConfig.serverUrl.replace(/\/+$/, '')}/d${currentViewerImage.path}`
        ) : ''}
        thumbSrc={currentViewerImage?.thumbUrl}
        imageInfo={currentViewerImage ? {
          name: currentViewerImage.name,
          path: currentViewerImage.path,
          size: currentViewerImage.size,
          category: currentViewerImage.label?.category,
          subcategory: currentViewerImage.label?.subcategory,
          tags: currentViewerImage.label?.tags,
          description: currentViewerImage.label?.description,
          nsfw: currentViewerImage.label?.confidence,
        } : undefined}
        onPrev={handleViewerPrev}
        onNext={handleViewerNext}
        hasPrev={viewerIndex > 0}
        hasNext={viewerIndex < viewerImages.length - 1}
        onEdit={() => currentViewerImage && handleEditImage(currentViewerImage)}
      />

      <MetadataEditor
        isOpen={editDialogOpen}
        onClose={() => setEditDialogOpen(false)}
        image={editingImage}
        onSaveSuccess={(updatedImage) => {
          // 1. Refresh global list (for sidebar counts etc)
          if (selectedPath) loadImages(selectedPath);

          // 2. Update local state immediately for fast UI feedback
          const updateItem = (img: ImageAsset) => {
            if (img.id === editingImage?.id) {
              return {
                ...img, ...updatedImage,
                label: { ...img.label, ...updatedImage.label }
              };
            }
            return img;
          };

          setImages(prev => prev.map(updateItem));
          setSearchResults(prev => prev.map(updateItem));

          if (viewerOpen) {
            setViewerImages(prev => prev.map(updateItem));
          }
        }}
      />

      {/* Delete Confirmation Dialog */}
      <AlertDialog open={deleteDialogOpen} onOpenChange={setDeleteDialogOpen}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>确认删除</AlertDialogTitle>
            <AlertDialogDescription>
              您确定要删除这 {selectedImageIds.size + selectedFolderPaths.size} 个项目 (图片/文件夹) 吗？此操作无法撤销。
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>取消</AlertDialogCancel>
            <AlertDialogAction
              className="bg-destructive text-destructive-foreground hover:bg-destructive/90"
              onClick={async () => {
                const inSearchMode = !!(searchQuery || selectedTagsFilter.length > 0);
                const sourceList = inSearchMode ? searchResults : images;
                const selectedImages = sourceList.filter(img => selectedImageIds.has(img.id));
                const folderPaths = Array.from(selectedFolderPaths);

                try {
                  let success = false;
                  let deletedCount = 0;

                  if (currentSource === 'alist') {
                    // AList模式：使用AList客户端直接调用AList API
                    const { getAListClient } = await import('@/api/alistClient');
                    const client = getAListClient();
                    if (!client) {
                      toast({ title: '删除失败', description: 'AList客户端未初始化', variant: 'destructive' });
                      return;
                    }

                    // 按目录分组文件
                    const groupedByDir: Record<string, string[]> = {};
                    for (const img of selectedImages) {
                      const dirPath = img.path.substring(0, img.path.lastIndexOf('/')) || '/';
                      const fileName = img.path.substring(img.path.lastIndexOf('/') + 1);
                      if (!groupedByDir[dirPath]) groupedByDir[dirPath] = [];
                      groupedByDir[dirPath].push(fileName);
                    }

                    // 删除文件夹（整个文件夹作为一个name）
                    for (const folderPath of folderPaths) {
                      const parentDir = folderPath.substring(0, folderPath.lastIndexOf('/')) || '/';
                      const folderName = folderPath.substring(folderPath.lastIndexOf('/') + 1);
                      if (!groupedByDir[parentDir]) groupedByDir[parentDir] = [];
                      groupedByDir[parentDir].push(folderName);
                    }

                    // 执行删除
                    for (const [dir, names] of Object.entries(groupedByDir)) {
                      const result = await client.delete(dir, names);
                      if (result.success) {
                        deletedCount += names.length;
                      }
                    }
                    success = deletedCount > 0;

                    // AList删除成功后清理数据库记录
                    if (success) {
                      const allPaths = [
                        ...selectedImages.map(img => img.path),
                        ...folderPaths
                      ];
                      try {
                        await fetch(getApiUrl('/api/results/delete'), {
                          method: 'POST',
                          headers: { 'Content-Type': 'application/json' },
                          body: JSON.stringify({ paths: allPaths })
                        });
                      } catch (e) {
                        console.error('Failed to cleanup DB records:', e);
                      }
                    }
                  } else {
                    // Local模式：调用后端API
                    const paths = [
                      ...selectedImages.map(img => img.path),
                      ...folderPaths
                    ];
                    const url = getApiUrl('/api/local/delete');
                    const res = await fetch(url, {
                      method: 'POST',
                      headers: { 'Content-Type': 'application/json' },
                      body: JSON.stringify({ paths })
                    });
                    const data = await res.json();
                    success = data.success;
                    deletedCount = data.deleted?.length || 0;
                    if (!success) {
                      toast({ title: '删除失败', description: JSON.stringify(data.errors), variant: 'destructive' });
                      return;
                    }
                  }

                  if (success) {
                    toast({ title: '删除成功', description: `已删除 ${deletedCount} 个项目` });
                    setSelectedImageIds(new Set());
                    setSelectedFolderPaths(new Set());
                    setDeleteDialogOpen(false);

                    // Local Refresh for immediate UI update
                    const deletedIds = new Set(Array.from(selectedImageIds));
                    if (inSearchMode) {
                      setSearchResults(prev => prev.filter(img => !deletedIds.has(img.id)));
                    } else {
                      if (selectedPath) loadImages(selectedPath);
                    }
                    setImages(prev => prev.filter(img => !deletedIds.has(img.id)));
                    // Refresh tag cloud
                    setRefreshTrigger(prev => prev + 1);
                  }
                } catch (e) {
                  toast({ title: '删除请求失败', description: String(e), variant: 'destructive' });
                }
              }}
            >
              确认删除
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>

      {/* Move/Copy Dialog */}
      <Dialog open={moveCopyDialogOpen} onOpenChange={setMoveCopyDialogOpen}>
        <DialogContent className="sm:max-w-md h-[500px] flex flex-col">
          <DialogHeader>
            <DialogTitle>{moveCopyMode === 'move' ? '移动到...' : '复制到...'}</DialogTitle>
            <DialogDescription>
              选择目标文件夹
            </DialogDescription>
          </DialogHeader>
          <div className="flex-1 flex flex-col gap-4 py-4 min-h-0">
            <div className="flex items-center gap-4">
              <Input value={opDestination} onChange={(e) => setOpDestination(e.target.value)} placeholder="目标路径" />
            </div>
            <ScrollArea className="flex-1 border rounded-md p-2">
              <FolderTree
                nodes={folderTree}
                selectedPath={opDestination}
                onSelectPath={(path) => setOpDestination(path)}
                onExpandPath={expandFolder}
              />
            </ScrollArea>
          </div>
          <DialogFooter>
            <Button variant="outline" onClick={() => setMoveCopyDialogOpen(false)}>取消</Button>
            <Button onClick={async () => {
              if (!opDestination) {
                toast({ title: '请选择目标路径', variant: 'destructive' });
                return;
              }
              const inSearchMode = !!(searchQuery || selectedTagsFilter.length > 0);
              const sourceList = inSearchMode ? searchResults : images;
              const selectedImages = sourceList.filter(img => selectedImageIds.has(img.id));
              const folderPaths = Array.from(selectedFolderPaths);

              try {
                let success = false;
                let processedCount = 0;

                if (currentSource === 'alist') {
                  // AList模式：使用AList客户端直接调用AList API
                  const { getAListClient } = await import('@/api/alistClient');
                  const client = getAListClient();
                  if (!client) {
                    toast({ title: '操作失败', description: 'AList客户端未初始化', variant: 'destructive' });
                    return;
                  }

                  // 按源目录分组文件
                  const groupedByDir: Record<string, string[]> = {};
                  for (const img of selectedImages) {
                    const dirPath = img.path.substring(0, img.path.lastIndexOf('/')) || '/';
                    const fileName = img.path.substring(img.path.lastIndexOf('/') + 1);
                    if (!groupedByDir[dirPath]) groupedByDir[dirPath] = [];
                    groupedByDir[dirPath].push(fileName);
                  }

                  // 处理文件夹
                  for (const folderPath of folderPaths) {
                    const parentDir = folderPath.substring(0, folderPath.lastIndexOf('/')) || '/';
                    const folderName = folderPath.substring(folderPath.lastIndexOf('/') + 1);
                    if (!groupedByDir[parentDir]) groupedByDir[parentDir] = [];
                    groupedByDir[parentDir].push(folderName);
                  }

                  // 执行移动/复制
                  for (const [srcDir, names] of Object.entries(groupedByDir)) {
                    const result = moveCopyMode === 'move'
                      ? await client.move(srcDir, opDestination, names)
                      : await client.copy(srcDir, opDestination, names);
                    if (result.success) {
                      processedCount += names.length;
                    }
                  }
                  success = processedCount > 0;
                } else {
                  // Local模式：调用后端API
                  const paths = [
                    ...selectedImages.map(img => img.path),
                    ...folderPaths
                  ];
                  const endpoint = moveCopyMode === 'move' ? '/api/local/move' : '/api/local/copy';
                  const url = getApiUrl(endpoint);
                  const res = await fetch(url, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ paths, destination: opDestination })
                  });
                  const data = await res.json();
                  success = data.success;
                  processedCount = moveCopyMode === 'move' ? data.moved?.length || 0 : data.copied?.length || 0;
                  if (!success) {
                    toast({ title: '操作部分失败', description: JSON.stringify(data.errors), variant: 'destructive' });
                  }
                }

                if (success) {
                  toast({
                    title: moveCopyMode === 'move' ? '移动成功' : '复制成功',
                    description: `已处理 ${processedCount} 个项目`
                  });
                  setSelectedImageIds(new Set());
                  setSelectedFolderPaths(new Set());
                  setMoveCopyDialogOpen(false);
                  if (selectedPath) loadImages(selectedPath);
                }
              } catch (e) {
                toast({ title: moveCopyMode === 'move' ? '移动失败' : '复制失败', description: String(e), variant: 'destructive' });
              }
            }}>
              {moveCopyMode === 'move' ? '移动' : '复制'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div >
  );
}
