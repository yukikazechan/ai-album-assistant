// AList 文件系统类型
export interface FsItem {
  name: string;
  path: string;
  size: number;
  is_dir: boolean;
  modified: string;
  thumb?: string;
  type?: number;
  imageCount?: number; // Added for recursive count
  // Extra metadata from local backend
  extra?: {
    classification?: {
      category: string;
      subcategory: string;
      tags: string[];
      description: string;
      confidence: number;
    }
  }
}

export interface FolderNode {
  name: string;
  path: string;
  children?: FolderNode[];
  imageCount?: number;
  isLoaded?: boolean;
  isExpanded?: boolean;
  isChecked?: boolean;
}

// 图片资产类型
export interface ImageAsset {
  id: string;
  path: string;
  name: string;
  size: number;
  format: string;
  modified: string;
  thumbUrl?: string;
  status: 'new' | 'thumbed' | 'labeled' | 'written' | 'skipped' | 'error';
  label?: ImageLabel;
}

export interface ImageLabel {
  category: string;
  subcategory?: string;
  album: string;
  tags: string[];
  caption: string;
  description?: string;
  confidence?: number;
  nsfw?: number;
}

// 配置类型
export interface AListConfig {
  serverUrl: string;
  authType: 'token' | 'password';
  token?: string;
  username?: string;
  password?: string;
  // New source field: 'alist' (default) or 'local'
  source?: 'alist' | 'local';
}

export interface ModelConfig {
  baseUrl: string;
  apiKey: string;
  model: string;
  provider?: 'openai' | 'gemini';
  customHeaders?: Record<string, string>;
  maxTokens?: number;
  temperature?: number;
}

export interface ClassifySettings {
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
  fastMode?: boolean;  // 快速模式：并发处理（但命名可能不一致）
  nsfwThreshold?: number; // NSFW 阈值
  // Prompt source fields
  categories?: string;
  subcategoryHints?: string;
  tagHints?: string;
  // Task mode for two-pass classification
  taskMode?: TaskMode;
  // Normalization batch size (25-500)
  normBatchSize?: number;
  // Move mode: copy or move files
  moveMode?: 'copy' | 'move';
}

// Task mode for two-pass classification system
export type TaskMode = 'tag_only' | 'organize' | 'full';

// 任务状态
export interface JobStatus {
  status: 'idle' | 'scanning' | 'thumbing' | 'labeling' | 'writing' | 'paused' | 'stopped' | 'done' | 'error';
  scanned: number;
  thumbed: number;
  labeled: number;
  written: number;
  failed: number;
  total: number;
  eta?: number;
  error?: string;
}


export interface ClassificationResult {
  category: string;
  subcategory?: string;
  tags: string[];
  description?: string;
  confidence: number;
}

export interface TaskResult {
  id: string;
  imagePath: string;
  thumbUrl?: string;
  classification?: ClassificationResult;
  status: string;
  processedAt?: string;
  error?: string;
}

