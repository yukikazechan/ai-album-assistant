import { useState, memo, useCallback, useMemo, useEffect } from 'react';
import { Check, AlertCircle, Clock, CheckCircle2, SkipForward, Loader2 } from 'lucide-react';
import { cn } from '@/lib/utils';
import { ImageAsset } from '@/api/types';
import { Badge } from '@/components/ui/badge';

interface ImageCardProps {
  image: ImageAsset;
  isSelected: boolean;
  onSelect: (id: string, additive: boolean) => void;
  onView?: (image: ImageAsset) => void;
  globalBlurNsfw?: boolean;
  nsfwThreshold?: number;
}

const statusConfig = {
  new: { icon: Clock, color: 'text-muted-foreground', bg: 'bg-muted' },
  thumbed: { icon: Loader2, color: 'text-blue-500', bg: 'bg-blue-500/10' },
  labeled: { icon: CheckCircle2, color: 'text-green-500', bg: 'bg-green-500/10' },
  written: { icon: Check, color: 'text-primary', bg: 'bg-primary/10' },
  skipped: { icon: SkipForward, color: 'text-muted-foreground', bg: 'bg-muted' },
  error: { icon: AlertCircle, color: 'text-destructive', bg: 'bg-destructive/10' },
};

const formatColors: Record<string, string> = {
  AVIF: 'bg-purple-500/20 text-purple-700 dark:text-purple-300',
  JXL: 'bg-pink-500/20 text-pink-700 dark:text-pink-300',
  HEIC: 'bg-orange-500/20 text-orange-700 dark:text-orange-300',
  WebP: 'bg-green-500/20 text-green-700 dark:text-green-300',
  JPG: 'bg-blue-500/20 text-blue-700 dark:text-blue-300',
  JPEG: 'bg-blue-500/20 text-blue-700 dark:text-blue-300',
  PNG: 'bg-cyan-500/20 text-cyan-700 dark:text-cyan-300',
};

function formatFileSize(bytes: number): string {
  if (bytes < 1024) return bytes + ' B';
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB';
  return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
}

function ImageCardComponent({ image, isSelected, onSelect, onView, globalBlurNsfw = true, nsfwThreshold = 0.7 }: ImageCardProps) {
  const [isBlurred, setIsBlurred] = useState(true);
  const [isLoaded, setIsLoaded] = useState(false);

  // 当全局开关切换时，重置本地状态 (强制跟随全局)
  useEffect(() => {
    setIsBlurred(true);
  }, [globalBlurNsfw]);

  // Memoize derived values
  const status = useMemo(() =>
    statusConfig[image.status as keyof typeof statusConfig] || statusConfig['new'],
    [image.status]
  );
  const StatusIcon = status.icon;
  const formatColor = useMemo(() =>
    formatColors[image.format.toUpperCase()] || 'bg-muted text-muted-foreground',
    [image.format]
  );

  // NSFW threshold for blur
  const nsfwScore = image.label?.confidence || 0;
  const isNsfw = nsfwScore >= nsfwThreshold;
  // 只有全局开启模糊 + 是NSFW + 本地未显示时才模糊
  const showBlur = globalBlurNsfw && isNsfw && isBlurred;

  // Memoize handlers
  const handleClick = useCallback((e: React.MouseEvent) => {
    onSelect(image.id, e.ctrlKey || e.metaKey || e.shiftKey);
  }, [image.id, onSelect]);

  const handleDoubleClick = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    if (onView) onView(image);
  }, [onView, image]);

  // 点击切换显示/隐藏
  const handleBlurToggle = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    setIsBlurred(prev => !prev);
  }, []);

  return (
    <div
      className={cn(
        'group relative rounded-lg overflow-hidden border bg-card cursor-pointer transition-all',
        isSelected ? 'ring-2 ring-primary border-primary' : 'hover:border-muted-foreground/50'
      )}
      onClick={handleClick}
      onDoubleClick={handleDoubleClick}
    >
      {/* 选中指示器 */}
      {isSelected && (
        <div className="absolute top-2 left-2 z-10 h-5 w-5 rounded-full bg-primary flex items-center justify-center">
          <Check className="h-3 w-3 text-primary-foreground" />
        </div>
      )}

      {/* 缩略图 */}
      <div className="aspect-[4/3] bg-muted relative">
        {image.thumbUrl ? (
          <img
            onLoad={() => setIsLoaded(true)}
            src={image.thumbUrl}
            alt={image.name}
            className={cn(
              "w-full h-full object-cover transition-all duration-500",
              !isLoaded && "opacity-0",
              showBlur && "blur-xl"
            )}
            loading="lazy"
            decoding="async"
          />
        ) : (
          <div className="w-full h-full flex items-center justify-center text-muted-foreground">
            <Loader2 className="h-8 w-8 animate-spin" />
          </div>
        )}

        {/* NSFW 模糊遮罩 - 点击显示 */}
        {showBlur && (
          <div
            className="absolute inset-0 bg-black/40 backdrop-blur-sm flex flex-col items-center justify-center cursor-pointer z-20"
            onClick={handleBlurToggle}
          >
            <span className="text-white text-xs font-medium mb-1">NSFW</span>
            <span className="text-white/70 text-[10px]">点击显示</span>
          </div>
        )}

        {/* 已显示的 NSFW 图片 - 点击隐藏按钮 */}
        {globalBlurNsfw && isNsfw && !isBlurred && (
          <div
            className="absolute top-2 left-2 z-20 bg-black/60 text-white text-[10px] px-2 py-1 rounded cursor-pointer hover:bg-black/80"
            onClick={handleBlurToggle}
          >
            点击隐藏
          </div>
        )}

        {/* 格式标签 */}
        <Badge
          variant="secondary"
          className={cn('absolute top-2 right-2 text-[10px] px-1.5 py-0', formatColor)}
        >
          {image.format}
        </Badge>

        {/* 状态图标 */}
        <div className={cn('absolute bottom-2 right-2 p-1 rounded-full', status.bg)}>
          <StatusIcon className={cn('h-3.5 w-3.5', status.color)} />
        </div>
      </div>

      {/* 信息 */}
      <div className="p-2">
        <p className="text-sm font-medium truncate text-foreground">{image.name}</p>
        <p className="text-xs text-muted-foreground">{formatFileSize(image.size)}</p>
        {image.label && (
          <div className="mt-2 space-y-2 align-top h-auto">
            {/* NSFW Rating - Only show if image was actually processed (has category or tags) */}
            {image.label.confidence !== undefined && image.label.confidence >= 0 &&
              (image.label.category || (image.label.tags && image.label.tags.length > 0)) && (
                <div className="flex">
                  <Badge
                    variant="outline"
                    className={cn(
                      "text-xs font-bold px-2 py-0.5 h-5",
                      image.label.confidence >= 0.7
                        ? "border-red-400 text-red-700 bg-red-50"
                        : image.label.confidence >= 0.4
                          ? "border-orange-400 text-orange-700 bg-orange-50"
                          : "border-green-400 text-green-700 bg-green-50"
                    )}
                  >
                    NSFW: {(image.label.confidence * 100).toFixed(0)}%
                  </Badge>
                </div>
              )}

            {image.label.tags && image.label.tags.length > 0 && (
              <div className="flex flex-wrap gap-1.5">
                {image.label.tags.slice(0, 15).map(tag => {
                  const colors = [
                    'border-red-200 bg-red-50 text-red-700',
                    'border-orange-200 bg-orange-50 text-orange-700',
                    'border-amber-200 bg-amber-50 text-amber-700',
                    'border-green-200 bg-green-50 text-green-700',
                    'border-emerald-200 bg-emerald-50 text-emerald-700',
                    'border-teal-200 bg-teal-50 text-teal-700',
                    'border-cyan-200 bg-cyan-50 text-cyan-700',
                    'border-blue-200 bg-blue-50 text-blue-700',
                    'border-indigo-200 bg-indigo-50 text-indigo-700',
                    'border-violet-200 bg-violet-50 text-violet-700',
                    'border-purple-200 bg-purple-50 text-purple-700',
                    'border-fuchsia-200 bg-fuchsia-50 text-fuchsia-700',
                    'border-pink-200 bg-pink-50 text-pink-700',
                    'border-rose-200 bg-rose-50 text-rose-700',
                  ];
                  // Simple deterministic hash
                  let hash = 0;
                  for (let i = 0; i < tag.length; i++) {
                    hash = tag.charCodeAt(i) + ((hash << 5) - hash);
                  }
                  const colorClass = colors[Math.abs(hash) % colors.length];

                  return (
                    <Badge key={tag} variant="outline" className={`text-xs px-2 py-0.5 h-5 ${colorClass}`}>
                      {tag}
                    </Badge>
                  );
                })}
                {image.label.tags.length > 15 && (
                  <span className="text-xs text-muted-foreground flex items-center">+{image.label.tags.length - 15}</span>
                )}
              </div>
            )}
          </div>
        )}
      </div>

      {image.label?.caption && (
        <div className="absolute inset-0 bg-transparent" title={image.label.caption} />
      )}
    </div>
  );
}

// Export memoized component to prevent unnecessary re-renders
export const ImageCard = memo(ImageCardComponent, (prevProps, nextProps) => {
  // Custom comparison for better performance
  return (
    prevProps.isSelected === nextProps.isSelected &&
    prevProps.globalBlurNsfw === nextProps.globalBlurNsfw &&
    prevProps.image.id === nextProps.image.id &&
    prevProps.image.status === nextProps.image.status &&
    prevProps.image.thumbUrl === nextProps.image.thumbUrl &&
    prevProps.image.label?.confidence === nextProps.image.label?.confidence &&
    prevProps.image.label?.tags?.length === nextProps.image.label?.tags?.length
  );
});
