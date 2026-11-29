import { useState, useCallback, useEffect, useRef } from 'react';
import { ChevronRight, ChevronDown, Folder, FolderOpen, ImageIcon, Loader2 } from 'lucide-react';
import { Checkbox } from '@/components/ui/checkbox';
import { cn } from '@/lib/utils';
import { FolderNode } from '@/api/types';

interface FolderTreeProps {
  nodes: FolderNode[];
  selectedPath?: string;
  onSelectPath: (path: string) => void;
  onCheckPath?: (path: string, checked: boolean) => void;
  onExpandPath?: (path: string) => Promise<FolderNode[]>;
  checkedPaths?: Set<string>;
  isLoading?: boolean;
}

export function FolderTree({
  nodes,
  selectedPath,
  onSelectPath,
  onCheckPath,
  onExpandPath,
  checkedPaths,
  isLoading
}: FolderTreeProps) {
  if (isLoading) {
    return (
      <div className="flex items-center justify-center py-8">
        <Loader2 className="h-6 w-6 animate-spin text-muted-foreground" />
      </div>
    );
  }

  if (nodes.length === 0) {
    return (
      <div className="text-center py-8 text-sm text-muted-foreground">
        连接 AList 后显示文件夹
      </div>
    );
  }

  return (
    <div className="py-2">
      {nodes.map((node) => (
        <FolderNodeItem
          key={node.path}
          node={node}
          selectedPath={selectedPath}
          onSelectPath={onSelectPath}
          onCheckPath={onCheckPath}
          onExpandPath={onExpandPath}
          checkedPaths={checkedPaths}
        />
      ))}
    </div>
  );
}

interface FolderNodeItemProps {
  node: FolderNode;
  // depth removed from visual calc, keeping checks if needed
  selectedPath?: string;
  onSelectPath: (path: string) => void;
  onCheckPath: (path: string, checked: boolean) => void;
  onExpandPath?: (path: string) => Promise<FolderNode[]>;
  checkedPaths?: Set<string>;
}

function FolderNodeItem({
  node,
  selectedPath,
  onSelectPath,
  onCheckPath,
  onExpandPath,
  checkedPaths
}: FolderNodeItemProps) {
  const [isExpanded, setIsExpanded] = useState(node.isExpanded ?? false);
  const [isLoading, setIsLoading] = useState(false);
  const [children, setChildren] = useState<FolderNode[]>(node.children || []);
  const itemRef = useRef<HTMLDivElement>(null);

  const hasChildren = children.length > 0 || !node.isLoaded;
  const isSelected = selectedPath === node.path;
  const isChecked = checkedPaths?.has(node.path) ?? false;

  // 同步外部状态
  useEffect(() => {
    if (node.children) {
      setChildren(node.children);
    }
  }, [node.children]);

  // Auto-expand logic (Simpler ancestor check)
  useEffect(() => {
    if (selectedPath && node.path && selectedPath.startsWith(node.path) && selectedPath !== node.path) {
      const sepChar = node.path.includes('\\') ? '\\' : '/';
      // Handle both separators just in case
      const normalizedNodePath = node.path.replace(/\\/g, '/');
      const normalizedSelected = selectedPath.replace(/\\/g, '/');

      const isAncestor = normalizedSelected.startsWith(normalizedNodePath + '/');

      if ((isAncestor || node.path === '/' || node.path.endsWith(':')) && !isExpanded) {
        if (!node.isLoaded && onExpandPath && !isLoading) {
          setIsLoading(true);
          onExpandPath(node.path).then(kids => {
            setChildren(kids);
            setIsExpanded(true);
          }).catch(console.error).finally(() => setIsLoading(false));
        } else {
          if (hasChildren) setIsExpanded(true);
        }
      }
    }
  }, [selectedPath, node.path, isExpanded, hasChildren, node.isLoaded, onExpandPath, isLoading]);

  // Auto-scroll to selection
  useEffect(() => {
    if (isSelected && itemRef.current) {
      itemRef.current.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
    }
  }, [isSelected]);

  const handleToggleExpand = async (e: React.MouseEvent) => {
    e.stopPropagation();

    if (isExpanded) {
      setIsExpanded(false);
      return;
    }

    if (!node.isLoaded && onExpandPath) {
      setIsLoading(true);
      try {
        const loadedChildren = await onExpandPath(node.path);
        setChildren(loadedChildren);
      } catch (error) {
        console.error('加载子目录失败:', error);
      } finally {
        setIsLoading(false);
      }
    }

    setIsExpanded(true);
  };

  return (
    <div className="select-none">
      <div
        ref={itemRef}
        className={cn(
          'group flex items-center gap-1.5 py-1 px-2 cursor-pointer rounded-md transition-all duration-200',
          'hover:bg-accent/80 hover:text-accent-foreground',
          isSelected ? 'bg-accent/20 text-blue-600 font-medium' : 'text-muted-foreground'
        )}
        onClick={() => onSelectPath(node.path)}
      >
        {/* 展开/折叠按钮 */}
        <button
          className="p-0.5 rounded-sm hover:bg-muted/80 text-muted-foreground/70 transition-colors"
          onClick={handleToggleExpand}
        >
          {isLoading ? (
            <Loader2 className="h-3.5 w-3.5 animate-spin" />
          ) : hasChildren ? (
            isExpanded ? (
              <ChevronDown className="h-3.5 w-3.5" />
            ) : (
              <ChevronRight className="h-3.5 w-3.5" />
            )
          ) : (
            <span className="w-3.5" />
          )}
        </button>

        {/* 复选框 - Only render if onCheckPath is provided */}
        {onCheckPath && (
          <div onClick={(e) => e.stopPropagation()}>
            <Checkbox
              checked={isChecked}
              onCheckedChange={(checked) => onCheckPath(node.path, checked as boolean)}
              className="h-3.5 w-3.5 data-[state=checked]:bg-blue-600 data-[state=checked]:border-blue-600"
            />
          </div>
        )}
        {/* 文件夹图标和名称 */}
        <div className="flex items-center gap-2 flex-1 min-w-0">
          {isExpanded ? (
            <FolderOpen className={cn("h-4 w-4 shrink-0 transition-colors", isSelected ? "text-blue-500 fill-blue-500/20" : "text-amber-400 fill-amber-400/20")} />
          ) : (
            <Folder className={cn("h-4 w-4 shrink-0 transition-colors", isSelected ? "text-blue-500 fill-blue-500/20" : "text-amber-400 fill-amber-400/20")} />
          )}
          <span className="text-[13px] truncate leading-none pt-0.5">{node.name}</span>

          {node.imageCount !== undefined && node.imageCount > 0 && (
            <span className="flex items-center gap-0.5 text-[10px] text-muted-foreground/80 ml-2 shrink-0 bg-secondary/80 px-1.5 py-0.5 rounded-full z-10">
              {node.imageCount}
            </span>
          )}
        </div>
      </div>

      {/* 子节点容器：添加缩进线 */}
      {isExpanded && children.length > 0 && (
        <div className="ml-[1.1rem] border-l border-border/40 pl-1 animation-expand">
          {children.map((child) => (
            <FolderNodeItem
              key={child.path}
              node={child}
              selectedPath={selectedPath}
              onSelectPath={onSelectPath}
              onCheckPath={onCheckPath}
              onExpandPath={onExpandPath}
              checkedPaths={checkedPaths}
            />
          ))}
        </div>
      )}
    </div>
  );
}
