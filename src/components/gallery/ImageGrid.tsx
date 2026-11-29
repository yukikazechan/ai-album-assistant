import { useRef, useCallback, useMemo, useState, useEffect } from 'react';
import * as ReactWindow from 'react-window';
import { ImageAsset } from '@/api/types';
import { ImageCard } from './ImageCard';
import { Loader2 } from 'lucide-react';
import { FolderCard } from '@/components/gallery/FolderCard';

// Defensive import for Grid/FixedSizeGrid
// @ts-expect-error - types might not match runtime export
const VirtualGrid = ReactWindow.FixedSizeGrid || ReactWindow.Grid;

interface ImageGridProps {
  images: ImageAsset[];
  folders?: { name: string; path: string }[];
  selectedIds: Set<string>;
  onSelect: (id: string, additive: boolean) => void;
  onView?: (image: ImageAsset) => void;
  onNavigateFolder?: (path: string) => void;
  isLoading?: boolean;
  selectedFolderPaths?: Set<string>;
  onSelectFolder?: (path: string, additive: boolean) => void;
  globalBlurNsfw?: boolean;
  nsfwThreshold?: number;
}

// 卡片尺寸配置 (放大以便更好预览)
const CARD_WIDTH = 260;
const CARD_HEIGHT = 360;
const GAP = 12;

export function ImageGrid({
  images,
  folders = [],
  selectedIds,
  onSelect,
  onView,
  onNavigateFolder,
  isLoading,
  selectedFolderPaths,
  onSelectFolder,
  globalBlurNsfw = true,
  nsfwThreshold = 0.7
}: ImageGridProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const [size, setSize] = useState({ width: 0, height: 0 });

  // 监听容器大小变化
  useEffect(() => {
    if (!containerRef.current) return;

    // 初始化大小
    setSize({
      width: containerRef.current.clientWidth,
      height: containerRef.current.clientHeight
    });

    const observer = new ResizeObserver(entries => {
      for (const entry of entries) {
        setSize({
          width: entry.contentRect.width,
          height: entry.contentRect.height
        });
      }
    });

    observer.observe(containerRef.current);

    return () => observer.disconnect();
  }, []);

  // 合并文件夹和图片到一个列表
  const allItems = useMemo(() => {
    const folderItems = folders.map(f => ({ type: 'folder' as const, data: f }));
    const imageItems = images.map(img => ({ type: 'image' as const, data: img }));
    return [...folderItems, ...imageItems];
  }, [folders, images]);

  // 计算列数
  const columnCount = Math.max(2, Math.floor((size.width - 20) / (CARD_WIDTH + GAP)));
  const rowCount = Math.ceil(allItems.length / columnCount);

  // 渲染单个单元格
  const Cell = useCallback(({ columnIndex, rowIndex, style }: { columnIndex: number; rowIndex: number; style: React.CSSProperties }) => {
    const index = rowIndex * columnCount + columnIndex;

    if (index >= allItems.length) return null;

    const item = allItems[index];

    return (
      <div style={{ ...style, padding: GAP / 2 }}>
        {item.type === 'folder' ? (
          <FolderCard
            name={item.data.name}
            path={item.data.path}
            isSelected={selectedFolderPaths?.has(item.data.path)}
            onClick={(e) => {
              if (e.ctrlKey || e.metaKey) {
                onSelectFolder?.(item.data.path, true);
              } else {
                onNavigateFolder?.(item.data.path);
              }
            }}
          />
        ) : (
          <ImageCard
            image={item.data}
            isSelected={selectedIds.has(item.data.id)}
            onSelect={onSelect}
            onView={onView}
            globalBlurNsfw={globalBlurNsfw}
            nsfwThreshold={nsfwThreshold}
          />
        )}
      </div>
    );
  }, [allItems, selectedIds, selectedFolderPaths, onSelect, onView, onNavigateFolder, onSelectFolder, globalBlurNsfw, nsfwThreshold, columnCount]);

  if (isLoading) {
    return (
      <div className="flex-1 flex items-center justify-center">
        <Loader2 className="h-8 w-8 animate-spin text-muted-foreground" />
      </div>
    );
  }

  if (allItems.length === 0) {
    return (
      <div className="flex-1 flex items-center justify-center text-muted-foreground">
        <div className="text-center">
          <p className="text-lg">没有图片或文件夹</p>
          <p className="text-sm">选择一个文件夹查看内容</p>
        </div>
      </div>
    );
  }

  // 200 items or less use normal grid (Temporary debug fix for VirtualGrid issues)
  if (allItems.length < 200) {
    return (
      <div className="flex-1 overflow-y-auto scrollbar-thin scrollbar-thumb-muted">
        <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-3 p-4 pb-20">
          {folders.map((folder) => (
            <FolderCard
              key={folder.path}
              name={folder.name}
              path={folder.path}
              isSelected={selectedFolderPaths?.has(folder.path)}
              onClick={(e) => {
                if (e.ctrlKey || e.metaKey) {
                  onSelectFolder?.(folder.path, true);
                } else {
                  onNavigateFolder?.(folder.path);
                }
              }}
            />
          ))}
          {images.map((image) => (
            <ImageCard
              key={image.id}
              image={image}
              isSelected={selectedIds.has(image.id)}
              onSelect={onSelect}
              onView={onView}
              globalBlurNsfw={globalBlurNsfw}
              nsfwThreshold={nsfwThreshold}
            />
          ))}
        </div>
      </div>
    );
  }

  // 检查 VirtualGrid 是否可用
  if (!VirtualGrid) {
    console.error("VirtualGrid not found in react-window exports:", ReactWindow);
    return (
      <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-3 p-4 pb-20">
        {folders.map((folder) => (
          <FolderCard
            key={folder.path}
            name={folder.name}
            path={folder.path}
            isSelected={selectedFolderPaths?.has(folder.path)}
            onClick={(e) => {
              if (e.ctrlKey || e.metaKey) {
                onSelectFolder?.(folder.path, true);
              } else {
                onNavigateFolder?.(folder.path);
              }
            }}
          />
        ))}
        {images.map((image) => (
          <ImageCard
            key={image.id}
            image={image}
            isSelected={selectedIds.has(image.id)}
            onSelect={onSelect}
            onView={onView}
            globalBlurNsfw={globalBlurNsfw}
            nsfwThreshold={nsfwThreshold}
          />
        ))}
      </div>
    );
  }

  // 虚拟滚动版本
  return (
    <div ref={containerRef} className="flex-1 overflow-hidden p-2 w-full h-full">
      {size.width > 0 && (
        <VirtualGrid
          columnCount={columnCount}
          columnWidth={CARD_WIDTH + GAP}
          height={size.height}
          rowCount={rowCount}
          rowHeight={CARD_HEIGHT + GAP}
          width={size.width}
          className="scrollbar-thin scrollbar-thumb-muted"
        >
          {/* eslint-disable-next-line @typescript-eslint/no-explicit-any */}
          {Cell as any}
        </VirtualGrid>
      )}

    </div>
  );
}
