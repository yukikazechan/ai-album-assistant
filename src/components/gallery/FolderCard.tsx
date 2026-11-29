import { FolderOpen, Folder } from 'lucide-react';
import { cn } from '@/lib/utils';

interface FolderCardProps {
    name: string;
    path: string;
    onClick?: (e: React.MouseEvent) => void;
    className?: string;
    isSelected?: boolean;
}

export function FolderCard({ name, path, onClick, className, isSelected }: FolderCardProps) {
    return (
        <div
            className={cn(
                "group relative aspect-square flex flex-col items-center justify-center p-4 cursor-pointer transition-all duration-200",
                "bg-gradient-to-br from-amber-50 to-amber-100/50 dark:from-amber-950/30 dark:to-amber-900/10",
                "rounded-xl border-2",
                isSelected
                    ? "border-blue-500 bg-blue-50/50 dark:border-blue-500 dark:bg-blue-900/20 ring-2 ring-blue-500/30"
                    : "border-amber-200/50 dark:border-amber-800/30 hover:border-amber-300 dark:hover:border-amber-700 hover:shadow-lg hover:scale-[1.02]",
                className
            )}
            onClick={onClick}
        >
            <div className="mb-3 text-amber-500/80 group-hover:text-amber-600 transition-colors">
                <Folder className="h-12 w-12 group-hover:hidden" />
                <FolderOpen className="h-12 w-12 hidden group-hover:block animate-in fade-in zoom-in duration-200" />
            </div>

            <div className="text-center w-full">
                <h3 className="font-medium text-sm text-amber-900 dark:text-amber-100 truncate px-2 w-full" title={name}>
                    {name}
                </h3>
                <p className="text-[10px] text-amber-600/70 dark:text-amber-400/60 mt-1 opacity-0 group-hover:opacity-100 transition-opacity">
                    点击进入
                </p>
            </div>
        </div>
    );
}
