import { Scan, Image, Tags, FileOutput, AlertCircle, Clock } from 'lucide-react';
import { Progress } from '@/components/ui/progress';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { JobStatus } from '@/api/types';
import { cn } from '@/lib/utils';

interface ProgressPanelProps {
  status: JobStatus;
}

const statusLabels: Record<JobStatus['status'], string> = {
  idle: '空闲',
  scanning: '扫描中...',
  thumbing: '生成缩略图...',
  labeling: '分类中...',
  writing: '整理中...',
  paused: '已暂停',
  stopped: '已停止',
  done: '完成',
  error: '错误',
};

function formatEta(seconds?: number): string {
  if (!seconds) return '--';
  if (seconds < 60) return `${seconds}秒`;
  if (seconds < 3600) return `${Math.floor(seconds / 60)}分${seconds % 60}秒`;
  return `${Math.floor(seconds / 3600)}时${Math.floor((seconds % 3600) / 60)}分`;
}

export function ProgressPanel({ status }: ProgressPanelProps) {
  const progress = status.total > 0 ? Math.round((status.labeled / status.total) * 100) : 0;
  const isRunning = ['scanning', 'thumbing', 'labeling', 'writing'].includes(status.status);

  const stats = [
    { icon: Scan, label: '已扫描', value: status.scanned, color: 'text-blue-500' },
    { icon: Image, label: '已缩略图', value: status.thumbed, color: 'text-cyan-500' },
    { icon: Tags, label: '已分类', value: status.labeled, color: 'text-green-500' },
    { icon: FileOutput, label: '已写回', value: status.written, color: 'text-primary' },
    { icon: AlertCircle, label: '失败', value: status.failed, color: 'text-destructive' },
  ];

  return (
    <Card>
      <CardHeader className="pb-3">
        <CardTitle className="text-sm font-medium flex items-center justify-between">
          <span>进度</span>
          <span className={cn(
            'text-xs font-normal px-2 py-0.5 rounded-full',
            isRunning ? 'bg-primary/10 text-primary' : 'bg-muted text-muted-foreground'
          )}>
            {statusLabels[status.status]}
          </span>
        </CardTitle>
      </CardHeader>
      <CardContent className="space-y-4">
        {/* 进度条 */}
        <div className="space-y-2">
          <div className="flex justify-between text-xs text-muted-foreground">
            <span>{progress}%</span>
            <span>{status.labeled} / {status.total || '--'}</span>
          </div>
          <Progress value={progress} className="h-2" />
        </div>

        {/* 统计数字 */}
        <div className="grid grid-cols-3 gap-2">
          {stats.map(({ icon: Icon, label, value, color }) => (
            <div key={label} className="text-center p-2 bg-muted/50 rounded-lg">
              <Icon className={cn('h-4 w-4 mx-auto mb-1', color)} />
              <p className="text-lg font-semibold text-foreground">{value}</p>
              <p className="text-[10px] text-muted-foreground">{label}</p>
            </div>
          ))}
        </div>

        {/* 预计剩余时间 */}
        {isRunning && (
          <div className="flex items-center justify-center gap-2 text-xs text-muted-foreground pt-2 border-t">
            <Clock className="h-3 w-3" />
            <span>预计剩余: {formatEta(status.eta)}</span>
          </div>
        )}

        {/* 错误信息 */}
        {status.error && (
          <div className="p-2 bg-destructive/10 rounded text-xs text-destructive">
            {status.error}
          </div>
        )}
      </CardContent>
    </Card>
  );
}
