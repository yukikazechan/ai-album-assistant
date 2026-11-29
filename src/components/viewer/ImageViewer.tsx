import { useState, useEffect, useCallback, useRef } from 'react';
import { X, ZoomIn, ZoomOut, RotateCw, ChevronLeft, ChevronRight, Maximize, Scan, Edit } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Badge } from '@/components/ui/badge';
import { cn } from '@/lib/utils';

interface ImageViewerProps {
    isOpen: boolean;
    onClose: () => void;
    imageSrc: string;
    thumbSrc?: string; // Optional thumbnail for progressive loading
    imageInfo?: {
        name: string;
        path: string;
        size: number;
        category?: string;
        subcategory?: string;
        tags?: string[];
        description?: string;
        nsfw?: number;
    };
    onPrev?: () => void;
    onNext?: () => void;
    hasPrev?: boolean;
    hasNext?: boolean;
    onEdit?: () => void;
}

export function ImageViewer({
    isOpen,
    onClose,
    imageSrc,
    thumbSrc,
    imageInfo,
    onPrev,
    onNext,
    hasPrev = false,
    hasNext = false,
    onEdit,
}: ImageViewerProps) {
    const [scale, setScale] = useState(1);
    const [thumbDimensions, setThumbDimensions] = useState({ width: 0, height: 0 }); // Track thumb size for aspect ratio
    const [rotation, setRotation] = useState(0);
    const [position, setPosition] = useState({ x: 0, y: 0 });
    const [isDragging, setIsDragging] = useState(false);
    const [dragStart, setDragStart] = useState({ x: 0, y: 0 });
    const [isImageLoaded, setIsImageLoaded] = useState(false);
    // Persist view mode across navigation: 'fit' | 'actual' | 'custom'
    const [viewMode, setViewMode] = useState<'fit' | 'actual' | 'custom'>('fit');

    // Target display size
    const TARGET_SIZE = 1000;

    const containerRef = useRef<HTMLDivElement>(null);

    // Reset state when image changes, respecting View Mode
    useEffect(() => {
        // Reset position and rotation always
        setRotation(0);
        setPosition({ x: 0, y: 0 });
        setIsImageLoaded(false);
        setThumbDimensions({ width: 0, height: 0 });

        // Scale is determined by viewMode in handleImageLoad
        // We don't reset scale to 1 here immediately, we let onLoad handle it to avoid jump
    }, [imageSrc]);

    // Mouse wheel zoom
    const handleWheel = useCallback((e: React.WheelEvent) => {
        e.preventDefault();
        const delta = e.deltaY > 0 ? -0.1 : 0.1;
        setScale((s) => {
            const newScale = Math.min(Math.max(s + delta, 0.05), 5); // Allow zooming down to 5%
            return newScale;
        });
        setViewMode('custom');
    }, []);

    // Drag to pan
    const canDrag = () => {
        if (!containerRef.current) return false;
        const img = containerRef.current.querySelector('img');
        if (!img) return false;

        const rect = img.getBoundingClientRect();
        const container = containerRef.current.getBoundingClientRect();

        // Allow drag if image is larger than container in any dimension
        // Use a small threshold (1px) to avoid float precision issues
        return rect.width > container.width + 1 || rect.height > container.height + 1;
    };

    const handleMouseDown = (e: React.MouseEvent) => {
        if (canDrag()) {
            setIsDragging(true);
            setDragStart({ x: e.clientX - position.x, y: e.clientY - position.y });
        }
    };

    const handleMouseMove = (e: React.MouseEvent) => {
        if (isDragging) {
            setPosition({
                x: e.clientX - dragStart.x,
                y: e.clientY - dragStart.y,
            });
        }
    };

    const handleMouseUp = () => {
        setIsDragging(false);
    };

    const handleFitToScreen = useCallback(() => {
        setViewMode('fit');
        if (!containerRef.current) return;
        const img = containerRef.current.querySelector('img');
        if (!img) return;

        const naturalWidth = img.naturalWidth;
        const naturalHeight = img.naturalHeight;

        if (naturalWidth && naturalHeight) {
            // Limit to max 1000x1000, centered
            const maxSize = 1000;
            const scaleToFit = Math.min(maxSize / naturalWidth, maxSize / naturalHeight, 1);
            setScale(scaleToFit);
            setPosition({ x: 0, y: 0 });
        }
    }, [containerRef]);

    const handleImageLoad = (e: React.SyntheticEvent<HTMLImageElement>) => {
        setIsImageLoaded(true);
        const img = e.currentTarget;
        const naturalWidth = img.naturalWidth;
        const naturalHeight = img.naturalHeight;

        // Apply scale based on current View Mode
        // New logic: limit max display size to TARGET_SIZE
        // Small images scale up, large images scale down
        if (viewMode === 'fit' || viewMode === 'custom') {
            // Calculate scale to fit within TARGET_SIZE
            const scaleToFit = Math.min(TARGET_SIZE / naturalWidth, TARGET_SIZE / naturalHeight);
            // Cap at reasonable max (e.g., 2x for tiny images)
            const finalScale = Math.min(scaleToFit, 2);
            setScale(finalScale);
            setViewMode('fit');
        } else if (viewMode === 'actual') {
            setScale(1);
        }
    };

    // Handle thumbnail load - store dimensions for aspect-correct container
    const handleThumbLoad = (e: React.SyntheticEvent<HTMLImageElement>) => {
        const img = e.currentTarget;
        const naturalWidth = img.naturalWidth;
        const naturalHeight = img.naturalHeight;

        // Calculate the display dimensions within TARGET_SIZE
        const scaleToFit = Math.min(TARGET_SIZE / naturalWidth, TARGET_SIZE / naturalHeight);
        const displayWidth = naturalWidth * scaleToFit;
        const displayHeight = naturalHeight * scaleToFit;
        setThumbDimensions({ width: displayWidth, height: displayHeight });
    };

    if (!isOpen) return null;

    const formatSize = (bytes: number) => {
        if (bytes < 1024) return `${bytes} B`;
        if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
        return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
    };

    const getNsfwLabel = (value: number) => {
        if (value <= 0.1) return { text: 'SFW', color: 'bg-green-500' };
        if (value <= 0.4) return { text: '轻微', color: 'bg-yellow-500' };
        if (value <= 0.7) return { text: 'NSFW', color: 'bg-orange-500' };
        return { text: '露骨', color: 'bg-red-500' };
    };

    return (
        <div
            className="fixed inset-0 z-50 bg-black/90 flex"
            onClick={(e) => e.target === e.currentTarget && onClose()}
        >
            {/* Main Image Area */}
            <div
                ref={containerRef}
                className="flex-1 flex items-center justify-center overflow-hidden cursor-move"
                onWheel={handleWheel}
                onMouseDown={handleMouseDown}
                onMouseMove={handleMouseMove}
                onMouseUp={handleMouseUp}
                onMouseLeave={handleMouseUp}
            >
                {/* Progressive Loading: Show thumb first (stretched to calculated size), then main image */}
                {thumbSrc && !isImageLoaded && (
                    <div
                        className="absolute"
                        style={{
                            width: thumbDimensions.width > 0 ? `${thumbDimensions.width}px` : `${TARGET_SIZE}px`,
                            height: thumbDimensions.height > 0 ? `${thumbDimensions.height}px` : `${TARGET_SIZE}px`,
                            transform: `translate(${position.x}px, ${position.y}px) rotate(${rotation}deg)`,
                            clipPath: 'inset(0)',
                        }}
                    >
                        <img
                            src={thumbSrc}
                            alt="Loading..."
                            className="w-full h-full select-none blur-lg object-fill"
                            draggable={false}
                            onLoad={handleThumbLoad}
                        />
                    </div>
                )}
                <img
                    src={imageSrc}
                    alt={imageInfo?.name || 'Image'}
                    className="max-w-none select-none"

                    draggable={false}
                    onLoad={handleImageLoad}
                    style={{
                        transform: `translate(${position.x}px, ${position.y}px) scale(${scale}) rotate(${rotation}deg)`,
                        transition: isDragging ? 'none' : 'transform 0.2s ease, opacity 0.3s ease',
                        opacity: isImageLoaded ? 1 : 0,
                    }}
                />
            </div>

            {/* Right Panel - Image Info */}
            <div className="w-80 bg-card border-l flex flex-col">
                {/* Header */}
                <div className="p-4 border-b flex items-center justify-between">
                    <h3 className="font-semibold text-sm truncate flex-1" title={imageInfo?.name}>
                        {imageInfo?.name || 'Image'}
                    </h3>
                    <Button variant="ghost" size="icon" onClick={onClose}>
                        <X className="h-4 w-4" />
                    </Button>
                </div>

                {/* Image Info */}
                <div className="flex-1 overflow-y-auto p-4 space-y-4">
                    {/* Category & Subcategory */}
                    {imageInfo?.category && (
                        <div>
                            <label className="text-xs text-muted-foreground">分类</label>
                            <div className="mt-1 text-sm">
                                {imageInfo.category}
                                {imageInfo.subcategory && ` / ${imageInfo.subcategory}`}
                            </div>
                        </div>
                    )}

                    {/* NSFW Rating */}
                    {imageInfo?.nsfw !== undefined && imageInfo.nsfw !== null && (
                        <div>
                            <label className="text-xs text-muted-foreground">NSFW 评级</label>
                            <div className="mt-1 flex items-center gap-2">
                                <div className="flex-1 h-2 bg-muted rounded-full overflow-hidden">
                                    <div
                                        className={cn('h-full', getNsfwLabel(imageInfo.nsfw).color)}
                                        style={{ width: `${imageInfo.nsfw * 100}%` }}
                                    />
                                </div>
                                <Badge variant="outline" className="text-xs">
                                    {imageInfo.nsfw <= 0.01 ? "NSFW: 0%" : `${getNsfwLabel(imageInfo.nsfw).text} (${(imageInfo.nsfw * 100).toFixed(0)}%)`}
                                </Badge>
                            </div>
                        </div>
                    )}

                    {/* Tags */}
                    {imageInfo?.tags && imageInfo.tags.length > 0 && (
                        <div>
                            <label className="text-xs text-muted-foreground">标签</label>
                            <div className="mt-1 flex flex-wrap gap-1">
                                {imageInfo.tags.map((tag, i) => (
                                    <Badge key={i} variant="secondary" className="text-xs">
                                        {tag}
                                    </Badge>
                                ))}
                            </div>
                        </div>
                    )}

                    {/* Description */}
                    {imageInfo?.description && (
                        <div>
                            <label className="text-xs text-muted-foreground">描述</label>
                            <p className="mt-1 text-sm text-muted-foreground">{imageInfo.description}</p>
                        </div>
                    )}

                    {/* File Info */}
                    <div className="space-y-2 pt-2 border-t">
                        <div>
                            <label className="text-xs text-muted-foreground">路径</label>
                            <p className="mt-1 text-xs break-all font-mono text-muted-foreground">
                                {imageInfo?.path}
                            </p>
                        </div>
                        <div>
                            <label className="text-xs text-muted-foreground">大小</label>
                            <p className="mt-1 text-sm">{formatSize(imageInfo?.size || 0)}</p>
                        </div>
                    </div>
                </div>

                {/* Actions */}
                <div className="p-4 border-t space-y-2">
                    {onEdit && (
                        <Button variant="outline" className="w-full" onClick={onEdit}>
                            <Edit className="h-4 w-4 mr-2" />
                            编辑标签
                        </Button>
                    )}
                </div>
            </div>

            {/* Top Toolbar */}
            <div className="absolute top-4 left-1/2 -translate-x-1/2 flex items-center gap-2 bg-black/50 rounded-lg px-3 py-2">
                <Button variant="ghost" size="icon" className="text-white" onClick={() => setScale((s) => Math.min(s + 0.25, 5))}>
                    <ZoomIn className="h-4 w-4" />
                </Button>
                <span className="text-white text-sm w-16 text-center">{Math.round(scale * 100)}%</span>
                <Button variant="ghost" size="icon" className="text-white" onClick={() => setScale((s) => Math.max(s - 0.25, 0.25))}>
                    <ZoomOut className="h-4 w-4" />
                </Button>
                <div className="w-px h-4 bg-white/30 mx-1" />
                <Button variant="ghost" size="icon" className="text-white" onClick={() => setRotation((r) => r + 90)}>
                    <RotateCw className="h-4 w-4" />
                </Button>
                <div className="w-px h-4 bg-white/30 mx-1" />
                <Button variant="ghost" size="icon" className="text-white" onClick={handleFitToScreen} title="适应屏幕">
                    <Scan className="h-4 w-4" />
                </Button>
                <Button
                    variant="ghost"
                    size="icon"
                    className="text-white"
                    onClick={() => {
                        setScale(1);
                        setRotation(0);
                        setPosition({ x: 0, y: 0 });
                    }}
                >
                    <span className="text-xs">1:1</span>
                </Button>
            </div>

            {/* Navigation Arrows */}
            {hasPrev && (
                <Button
                    variant="ghost"
                    size="icon"
                    className="absolute left-4 top-1/2 -translate-y-1/2 text-white bg-black/30 hover:bg-black/50 h-12 w-12"
                    onClick={onPrev}
                >
                    <ChevronLeft className="h-8 w-8" />
                </Button>
            )}
            {hasNext && (
                <Button
                    variant="ghost"
                    size="icon"
                    className="absolute right-[340px] top-1/2 -translate-y-1/2 text-white bg-black/30 hover:bg-black/50 h-12 w-12"
                    onClick={onNext}
                >
                    <ChevronRight className="h-8 w-8" />
                </Button>
            )}
        </div>
    );
}
