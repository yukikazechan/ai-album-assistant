import { useState, useEffect } from 'react';
import { getApiUrl } from '@/api/config';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { ScrollArea } from '@/components/ui/scroll-area';
import { Loader2, ChevronDown, ChevronUp, X, ChevronLeft, ChevronRight } from 'lucide-react';
import { cn } from '@/lib/utils';

interface TagCloudProps {
    basePath?: string;
    selectedTags?: string[];
    onTagSelect: (tag: string, additive: boolean) => void;
    onClearTags?: () => void;
    refreshTrigger?: number; // External signal to reload
}

const stringToColor = (str: string) => {
    let hash = 0;
    for (let i = 0; i < str.length; i++) {
        hash = str.charCodeAt(i) + ((hash << 5) - hash);
    }
    const hue = Math.abs(hash % 360);
    return {
        // Transparent pastel background
        bg: `hsla(${hue}, 70%, 50%, 0.1)`,
        // Slightly stronger border/text
        text: `hsl(${hue}, 70%, 35%)`,
        border: `hsla(${hue}, 70%, 50%, 0.2)`
    };
};

export function TagCloud({ basePath, selectedTags = [], onTagSelect, onClearTags, refreshTrigger = 0 }: TagCloudProps) {
    const [tags, setTags] = useState<[string, number][]>([]);
    const [totalTags, setTotalTags] = useState(0);
    const [page, setPage] = useState(1);
    const pageSize = 70; // User requested 70
    const [isExpanded, setIsExpanded] = useState(false);

    const [isLoading, setIsLoading] = useState(false);
    const [error, setError] = useState<string | null>(null);

    useEffect(() => {
        setPage(1); // Reset page on path change
    }, [basePath]);

    useEffect(() => {
        // Fetch tags
        const fetchTags = async () => {
            setIsLoading(true);
            setError(null);
            try {
                // Use helper for URL
                // If getApiUrl returns full URL (http://localhost:8000/...), new URL() second arg is ignored if first is absolute?
                // Actually getApiUrl returns "http://localhost:8000/api..." or "/api..."
                // If it returns relative, we need origin. 
                // Let's simpler logic:
                const endpoint = getApiUrl('/api/results/tags');
                const urlObj = new URL(endpoint, window.location.origin); // safe even if endpoint is absolute

                if (basePath) urlObj.searchParams.set('basePath', basePath);
                urlObj.searchParams.set('page', page.toString());
                urlObj.searchParams.set('limit', pageSize.toString());

                const res = await fetch(urlObj.toString());
                if (!res.ok) throw new Error('Failed to fetch tags');

                // Backend now returns object { tags: [], total: N }
                const data = await res.json();

                if (Array.isArray(data)) {
                    // Fallback for old API if cached or delay
                    setTags(data);
                    setTotalTags(data.length);
                } else {
                    setTags(data.tags || []);
                    setTotalTags(data.total || 0);
                }
            } catch (err) {
                setError(String(err));
            } finally {
                setIsLoading(false);
            }
        };

        fetchTags();
    }, [basePath, refreshTrigger, page]);

    if (isLoading && tags.length === 0) {
        return (
            <div className="flex items-center gap-2 text-sm text-muted-foreground p-2">
                <Loader2 className="h-4 w-4 animate-spin" />
                加载标签中...
            </div>
        );
    }

    if (error) {
        return <div className="text-sm text-destructive p-2">加载标签失败</div>;
    }

    if (tags.length === 0) {
        return null; // Don't show if no tags
    }

    // const visibleTags = isExpanded ? tags : tags.slice(0, 30); // Handled by pagination
    const visibleTags = tags;

    return (
        <div className="space-y-3">
            {/* Selected Tags Display - Always Visible */}
            {selectedTags.length > 0 && (
                <div className="flex flex-wrap gap-2 p-2.5 bg-muted/40 rounded-md border border-border/40 text-sm">
                    <span className="text-xs text-muted-foreground font-medium self-center mr-1">已选:</span>
                    {selectedTags.map(tag => (
                        <Badge
                            key={tag}
                            variant="default"
                            className="cursor-pointer hover:bg-primary/90 pr-1.5 h-6"
                            onClick={() => onTagSelect(tag, true)}
                        >
                            {tag}
                            <X className="h-3 w-3 ml-1 opacity-70 hover:opacity-100" />
                        </Badge>
                    ))}
                    {onClearTags && (
                        <Button variant="ghost" size="sm" className="h-5 px-2 text-[10px] ml-auto hover:bg-destructive/10 hover:text-destructive" onClick={onClearTags}>
                            清除
                        </Button>
                    )}
                </div>
            )}

            <div className="space-y-1 relative group">
                {/* Cloud Container */}
                <div className={cn(
                    "flex flex-wrap gap-2 items-center transition-all duration-500 ease-in-out pl-1",
                    !isExpanded && "max-h-0 overflow-hidden py-0 opacity-0"
                )}>
                    {visibleTags.map(([tag, count]) => {
                        const isSelected = selectedTags.includes(tag);
                        if (isSelected) return null;

                        const colors = stringToColor(tag);
                        return (
                            <Badge
                                key={tag}
                                variant="outline"
                                className={cn(
                                    "cursor-pointer transition-all border h-6 px-2",
                                    "hover:scale-105 hover:bg-opacity-20"
                                )}
                                style={{
                                    backgroundColor: colors.bg,
                                    color: colors.text,
                                    borderColor: colors.border
                                }}
                                onClick={(e) => {
                                    const isAdditive = e.ctrlKey || e.metaKey;
                                    onTagSelect(tag, isAdditive);
                                }}
                            >
                                {tag}
                                <span className="ml-1 text-[10px] opacity-60">
                                    {count}
                                </span>
                            </Badge>
                        );
                    })}
                </div>

                {/* Fade Overlay */}
                {/* Fade Overlay - Only show if expanded partially? No, full collapse means no overlay needed */}{/* 
                {!isExpanded && visibleTags.length > 15 && (
                    <div className="absolute bottom-0 left-0 right-0 h-12 bg-gradient-to-t from-background to-transparent pointer-events-none" />
                )} 
                */}
            </div>

            {/* Footer Controls: Pagination + Toggle */}
            <div className="flex items-center justify-between pt-1 border-t border-dashed border-border/30 mt-1">
                {/* Pagination */}
                <div className="flex items-center gap-1">
                    {totalTags > pageSize && (
                        <>
                            <Button
                                variant="ghost"
                                size="sm"
                                className="h-6 w-6 p-0"
                                disabled={page <= 1 || isLoading}
                                onClick={() => setPage(p => p - 1)}
                            >
                                <ChevronLeft className="h-4 w-4" />
                            </Button>
                            <span className="text-[10px] text-muted-foreground min-w-[3rem] text-center font-mono">
                                {page} / {Math.ceil(totalTags / pageSize)}
                            </span>
                            <Button
                                variant="ghost"
                                size="sm"
                                className="h-6 w-6 p-0"
                                disabled={page >= Math.ceil(totalTags / pageSize) || isLoading}
                                onClick={() => setPage(p => p + 1)}
                            >
                                <ChevronRight className="h-4 w-4" />
                            </Button>
                        </>
                    )}
                </div>

                {/* Toggle */}
                <Button
                    variant="ghost"
                    size="sm"
                    className="h-6 px-2 text-[10px] text-muted-foreground hover:text-foreground"
                    onClick={() => setIsExpanded(!isExpanded)}
                >
                    {isExpanded ? (
                        <span className="flex items-center gap-1">收起 <ChevronUp className="h-3 w-3" /></span>
                    ) : (
                        <span className="flex items-center gap-1">展开标签 ({totalTags}) <ChevronDown className="h-3 w-3" /></span>
                    )}
                </Button>
            </div>
        </div>
    );
}
