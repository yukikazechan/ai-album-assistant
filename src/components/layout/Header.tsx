import { Moon, Sun, Wifi, WifiOff, HelpCircle, ChevronLeft, ChevronRight } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { useState } from 'react';
import { Dialog, DialogContent, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from '@/components/ui/tooltip';

interface HeaderProps {
  isConnected?: boolean;
}

// 教程步骤 - 丰富视觉版
const tutorialSteps = [
  {
    title: "欢迎使用",
    emoji: "🎨",
    content: (
      <div className="space-y-4">
        <p className="text-sm">这是一个 <span className="text-primary font-medium">AI 驱动</span>的图片分类整理工具，可以帮你：</p>
        <ul className="text-sm space-y-2">
          <li className="flex items-center gap-2"><span className="text-blue-500">🔍</span> 自动识别图片内容（人物、场景、风格等）</li>
          <li className="flex items-center gap-2"><span className="text-green-500">📁</span> 按分类创建文件夹结构</li>
          <li className="flex items-center gap-2"><span className="text-purple-500">✨</span> 批量整理到对应目录</li>
        </ul>
        <p className="text-xs text-muted-foreground">🌐 支持 AList 网盘和本地文件夹</p>
      </div>
    )
  },
  {
    title: "第一步：配置数据源",
    emoji: "💾",
    content: (
      <div className="space-y-3 text-sm">
        <div className="flex items-start gap-2">
          <span className="text-blue-500">🌐</span>
          <div><strong>AList 模式</strong>：填写服务器地址和 Token，用于访问网盘/NAS</div>
        </div>
        <div className="flex items-start gap-2">
          <span className="text-green-500">💻</span>
          <div><strong>本地模式</strong>：直接选择电脑上的文件夹</div>
        </div>
        <div className="p-2 bg-blue-500/10 text-blue-700 rounded text-xs">
          💡 配置完成后点击"测试连接"验证
        </div>
      </div>
    )
  },
  {
    title: "第二步：配置 AI 模型",
    emoji: "🧠",
    content: (
      <div className="space-y-3 text-sm">
        <p>需要一个支持视觉的多模态 AI 模型：</p>
        <ul className="space-y-1 text-muted-foreground text-xs">
          <li>• <strong>API 地址</strong>：模型服务的 Base URL</li>
          <li>• <strong>API 密钥</strong>：你的 API Key</li>
          <li>• <strong>模型名称</strong>：填写对应模型的名称</li>
        </ul>
        <div className="p-2 bg-purple-500/10 text-purple-700 rounded text-xs">
          💡 支持 OpenAI API 兼容模型（含本地 Ollama）和 Gemini 原生接口
        </div>
      </div>
    )
  },
  {
    title: "第三步：选择处理模式",
    emoji: "⚙️",
    content: (
      <div className="space-y-3 text-sm">
        <div className="p-2 border-2 border-primary/50 rounded bg-primary/5">
          <p className="font-medium text-primary">✨ 完整流程（推荐）</p>
          <p className="text-xs text-muted-foreground">扫描 → AI分类 → 规范化 → 复制/移动</p>
        </div>
        <div className="p-2 border rounded">
          <p className="font-medium">🏷️ 仅打标签</p>
          <p className="text-xs text-muted-foreground">只做 AI 分类，不移动文件</p>
        </div>
        <div className="p-2 border rounded">
          <p className="font-medium">🔀 两轮模式</p>
          <p className="text-xs text-muted-foreground">先打标签预览，确认后再整理</p>
        </div>
      </div>
    )
  },
  {
    title: "第四步：开始任务",
    emoji: "🚀",
    content: (
      <div className="space-y-3 text-sm">
        <ol className="space-y-2">
          <li className="flex items-start gap-2">
            <span className="w-5 h-5 bg-primary text-primary-foreground rounded-full flex items-center justify-center text-xs shrink-0">1</span>
            <span>在左侧文件夹树勾选要处理的目录，或进入需要处理的目录路径</span>
          </li>
          <li className="flex items-start gap-2">
            <span className="w-5 h-5 bg-primary text-primary-foreground rounded-full flex items-center justify-center text-xs shrink-0">2</span>
            <span>调整右侧的处理参数（可选）</span>
          </li>
          <li className="flex items-start gap-2">
            <span className="w-5 h-5 bg-primary text-primary-foreground rounded-full flex items-center justify-center text-xs shrink-0">3</span>
            <span>点击"开始任务"按钮</span>
          </li>
        </ol>
        <div className="p-2 bg-green-500/10 text-green-700 rounded text-xs">
          ✅ 处理完成后可在网格视图查看分类标签详情
        </div>
      </div>
    )
  }
];

// 底部版权信息
const CopyrightFooter = () => (
  <p className="text-xs text-center text-muted-foreground pt-2 border-t mt-2">
    @arikacips 2026
  </p>
);

export function Header({ isConnected = false }: HeaderProps) {
  const [isDark, setIsDark] = useState(false);
  const [showHelp, setShowHelp] = useState(false);
  const [currentStep, setCurrentStep] = useState(0);

  const toggleTheme = () => {
    setIsDark(!isDark);
    document.documentElement.classList.toggle('dark');
  };

  const nextStep = () => setCurrentStep(prev => Math.min(prev + 1, tutorialSteps.length - 1));
  const prevStep = () => setCurrentStep(prev => Math.max(prev - 1, 0));

  return (
    <>
      <header className="h-14 border-b bg-card flex items-center justify-between px-4">
        <div className="flex items-center gap-3">
          <h1 className="text-xl font-semibold text-foreground">AList 图片分类</h1>
          <div className="flex items-center gap-1.5 text-sm">
            {isConnected ? (
              <>
                <Wifi className="h-4 w-4 text-green-500" />
                <span className="text-muted-foreground">已连接</span>
              </>
            ) : (
              <>
                <WifiOff className="h-4 w-4 text-destructive" />
                <span className="text-muted-foreground">未连接</span>
              </>
            )}
          </div>
        </div>
        <div className="flex items-center gap-1">
          <TooltipProvider delayDuration={300}>
            <Tooltip>
              <TooltipTrigger asChild>
                <Button variant="ghost" size="icon" onClick={() => { setShowHelp(true); setCurrentStep(0); }}>
                  <HelpCircle className="h-5 w-5" />
                </Button>
              </TooltipTrigger>
              <TooltipContent>使用帮助</TooltipContent>
            </Tooltip>
          </TooltipProvider>
          <Button variant="ghost" size="icon" onClick={toggleTheme}>
            {isDark ? <Sun className="h-5 w-5" /> : <Moon className="h-5 w-5" />}
          </Button>
        </div>
      </header>

      {/* 翻页式教程弹窗 */}
      <Dialog open={showHelp} onOpenChange={setShowHelp}>
        <DialogContent className="max-w-sm">
          <DialogHeader>
            <DialogTitle className="flex items-center gap-2">
              <span className="text-2xl">{tutorialSteps[currentStep].emoji}</span>
              {tutorialSteps[currentStep].title}
            </DialogTitle>
          </DialogHeader>

          <div className="py-4 min-h-[180px]">
            {tutorialSteps[currentStep].content}
          </div>

          {/* 分页指示器 + 导航按钮 */}
          <div className="flex items-center justify-between pt-3 border-t">
            <Button
              variant="ghost"
              size="sm"
              onClick={prevStep}
              disabled={currentStep === 0}
            >
              <ChevronLeft className="h-4 w-4 mr-1" />
              上一步
            </Button>

            <div className="flex gap-1.5">
              {tutorialSteps.map((_, i) => (
                <button
                  key={i}
                  onClick={() => setCurrentStep(i)}
                  className={`w-2 h-2 rounded-full transition-colors ${i === currentStep ? 'bg-primary' : 'bg-muted-foreground/30'
                    }`}
                />
              ))}
            </div>

            {currentStep < tutorialSteps.length - 1 ? (
              <Button size="sm" onClick={nextStep}>
                下一步
                <ChevronRight className="h-4 w-4 ml-1" />
              </Button>
            ) : (
              <Button size="sm" onClick={() => setShowHelp(false)}>
                开始使用
              </Button>
            )}
          </div>

          <CopyrightFooter />
        </DialogContent>
      </Dialog>
    </>
  );
}
