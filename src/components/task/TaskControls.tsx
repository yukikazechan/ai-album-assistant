import { Play, Pause, Square, RotateCcw, Scan, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { JobStatus } from '@/api/types';

interface TaskControlsProps {
  status: JobStatus;
  onScan: () => void;
  onStart: () => void;
  onPause: () => void;
  onResume: () => void;
  onStop: () => void;
  onClearDatabase?: () => void;
}

export function TaskControls({ status, onScan, onStart, onPause, onResume, onStop, onClearDatabase }: TaskControlsProps) {
  const isIdle = status.status === 'idle' || status.status === 'stopped';
  const isRunning = ['scanning', 'thumbing', 'labeling', 'writing'].includes(status.status);
  const isPaused = status.status === 'paused';
  const isDone = status.status === 'done';

  return (
    <Card>
      <CardHeader className="pb-3">
        <CardTitle className="text-sm font-medium">任务控制</CardTitle>
      </CardHeader>
      <CardContent className="space-y-3">
        <div className="grid grid-cols-2 gap-2">
          <Button
            variant="outline"
            size="sm"
            onClick={onScan}
            disabled={isRunning}
            className="w-full"
          >
            <Scan className="h-4 w-4 mr-1" />
            扫描
          </Button>

          {isIdle || isDone ? (
            <Button
              size="sm"
              onClick={onStart}
              className="w-full"
            >
              <Play className="h-4 w-4 mr-1" />
              开始分类
            </Button>
          ) : isPaused ? (
            <Button
              size="sm"
              onClick={onResume}
              className="w-full"
            >
              <RotateCcw className="h-4 w-4 mr-1" />
              继续
            </Button>
          ) : (
            <Button
              variant="secondary"
              size="sm"
              onClick={onPause}
              className="w-full"
            >
              <Pause className="h-4 w-4 mr-1" />
              暂停
            </Button>
          )}
        </div>

        {(isRunning || isPaused) && (
          <Button
            variant="destructive"
            size="sm"
            onClick={onStop}
            className="w-full"
          >
            <Square className="h-4 w-4 mr-1" />
            停止
          </Button>
        )}

        {isIdle && onClearDatabase && (
          <Button
            variant="ghost"
            size="sm"
            onClick={onClearDatabase}
            className="w-full text-muted-foreground hover:text-destructive"
          >
            <Trash2 className="h-4 w-4 mr-1" />
            清除数据库
          </Button>
        )}
      </CardContent>
    </Card>
  );
}
