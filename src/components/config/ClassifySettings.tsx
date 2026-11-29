import { useState, useEffect } from 'react';
import { toast } from '@/hooks/use-toast';
import { Settings, FolderOutput, FileText, ChevronDown, ChevronUp, Cog, Folder, Zap, Save, HelpCircle, Info } from 'lucide-react';
import { Label } from '@/components/ui/label';
import { Input } from '@/components/ui/input';
import { Slider } from '@/components/ui/slider';
import { Switch } from '@/components/ui/switch';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Button } from '@/components/ui/button';
import { Textarea } from '@/components/ui/textarea';
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion';
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from '@/components/ui/tooltip';
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogDescription } from '@/components/ui/dialog';
import { ClassifySettings as ClassifySettingsType } from '@/api/types';

interface ClassifySettingsProps {
  settings: ClassifySettingsType;
  onChange: (settings: ClassifySettingsType) => void;
  onSave?: () => void;
}

// Helper for labels with tooltips
function LabelWithTooltip({ children, tooltip, className }: { children: React.ReactNode, tooltip: string, className?: string }) {
  return (
    <div className={`flex items-center gap-1.5 ${className}`}>
      <Label className="text-xs">{children}</Label>
      <TooltipProvider delayDuration={300}>
        <Tooltip>
          <TooltipTrigger asChild>
            <HelpCircle className="h-3 w-3 text-muted-foreground/60 cursor-help hover:text-primary transition-colors" />
          </TooltipTrigger>
          <TooltipContent side="right" className="max-w-[260px] text-xs bg-popover/95 backdrop-blur-sm border-border/50 shadow-xl">
            <p>{tooltip}</p>
          </TooltipContent>
        </Tooltip>
      </TooltipProvider>
    </div>
  );
}

// Generate prompt from simple inputs
function generatePromptFromInputs(categories: string, subcategoryHints: string, tagHints: string): string {
  return `You are an expert image classifier.

For EACH image, provide a JSON object:

1. **category** - Main category in {language}: ${categories}

2. **subcategory** - Subcategory path in {language}, max {subcategory_depth} levels, separated by '/'.
   - DO NOT repeat category in subcategory!
   - Hints: ${subcategoryHints}
   - If no meaningful subcategory, leave empty string ""
   
3. **tags** - 5-10 tags. IMPORTANT: Tags should be MULTILINGUAL (Mix Chinese/English/Japanese) for better searchability!
   - Include: ${tagHints}
   - Example: ["胡桃", "Hu Tao", "原神", "Genshin Impact"]

4. **description** - One sentence in {language}

5. **nsfw** - NSFW rating from 0.00 to 1.00. Be PRECISE, use varied decimal values:
   - 0.00-0.10: Completely safe, no skin, normal clothing
   - 0.11-0.25: Slightly suggestive (cute pose, slight cleavage)  
   - 0.26-0.40: Mildly suggestive (swimsuit, short skirt, exposed midriff)
   - 0.41-0.55: Moderately revealing (lingerie visible, provocative pose)
   - 0.56-0.70: Significantly revealing (underwear only, very provocative)
   - 0.71-0.85: Explicit partial nudity
   - 0.86-0.95: Explicit full content
   - 0.96-1.00: Extreme explicit content
   
   IMPORTANT: Use the FULL range (0.00-1.00), not just round numbers!

CRITICAL RULES:
- ALL output (category, subcategory, tags, description) MUST be in {language}
- subcategory should NOT duplicate category name
- If unsure about subcategory, use simpler path or empty string

Output JSON array ONLY, no markdown:
[{"id": "0", "category": "游戏", "subcategory": "原神/胡桃", "tags": ["胡桃", "原神"], "description": "一张胡桃的插图", "nsfw": 0.15}]`;
}

// Default values for inputs
const DEFAULT_CATEGORIES = "动漫、游戏、漫画、插画、摄影、壁纸、梗图、截图、文档、美食、自然、人物";
const DEFAULT_SUBCATEGORY_HINTS = "作品名、角色名";
const DEFAULT_TAG_HINTS = "角色名、画风、内容描述、系列名、是否R18";

export function ClassifySettings({ settings, onChange, onSave }: ClassifySettingsProps) {
  const [showPromptEditor, setShowPromptEditor] = useState(false);
  const [showHelp, setShowHelp] = useState(false);
  const [showProcessingHelp, setShowProcessingHelp] = useState(false);
  const [showOutputHelp, setShowOutputHelp] = useState(false);
  const [showAdvancedHelp, setShowAdvancedHelp] = useState(false);

  // Use values from settings or defaults
  const categories = settings.categories ?? DEFAULT_CATEGORIES;
  const subcategoryHints = settings.subcategoryHints ?? DEFAULT_SUBCATEGORY_HINTS;
  const tagHints = settings.tagHints ?? DEFAULT_TAG_HINTS;

  // Generate default prompt
  const defaultPrompt = generatePromptFromInputs(DEFAULT_CATEGORIES, DEFAULT_SUBCATEGORY_HINTS, DEFAULT_TAG_HINTS);

  // Apply inputs to generate new prompt
  const handleApplyInputs = () => {
    const newPrompt = generatePromptFromInputs(categories, subcategoryHints, tagHints);
    // Also save the inputs themselves so they persist
    onChange({
      ...settings,
      customPrompt: newPrompt,
      categories,
      subcategoryHints,
      tagHints
    });
    toast({ title: '提示词已更新', description: '已根据输入框内容生成新的提示词' });
  };

  // Helper to update input state (which is now part of settings)
  const updateInput = (field: keyof ClassifySettingsType, value: string) => {
    // We update the setting immediately so the UI reflects it (controlled input)
    // But we DON'T regen the prompt automatically to avoid spamming updates
    // The prompt is only regen'd when "Apply" is clicked.
    onChange({ ...settings, [field]: value });
  }

  // Reset to defaults
  const handleResetDefaults = () => {
    onChange({
      ...settings,
      customPrompt: undefined,
      categories: DEFAULT_CATEGORIES,
      subcategoryHints: DEFAULT_SUBCATEGORY_HINTS,
      tagHints: DEFAULT_TAG_HINTS
    });
    toast({ title: '已恢复默认', description: '提示词和输入框已重置' });
  };

  return (
    <>
      <Card className="border-0 shadow-none">
        <CardHeader className="pb-2 flex flex-row items-center justify-between px-0">
          <CardTitle className="text-sm font-medium flex items-center gap-2">
            <Settings className="h-4 w-4" />
            分类参数
          </CardTitle>
          {onSave && (
            <Button size="sm" variant="outline" className="h-7 text-xs" onClick={onSave}>
              保存设置
            </Button>
          )}
        </CardHeader>
        <CardContent className="px-0 space-y-2">
          <Accordion type="multiple" defaultValue={["processing", "output"]} className="w-full">

            {/* 任务模式选择器 - 两轮分类系统 */}
            <div className="mb-3 p-3 bg-muted/30 rounded-lg border">
              <div className="flex items-center justify-between mb-2">
                <div className="flex items-center gap-2">
                  <Label className="text-xs font-medium">任务模式</Label>
                  <TooltipProvider delayDuration={300}>
                    <Tooltip>
                      <TooltipTrigger asChild>
                        <button
                          type="button"
                          className="h-5 w-5 rounded-full bg-primary/10 text-primary hover:bg-primary/20 flex items-center justify-center text-xs font-bold"
                          onClick={() => setShowHelp(true)}
                        >
                          ?
                        </button>
                      </TooltipTrigger>
                      <TooltipContent side="right" className="text-xs max-w-xs">
                        点击查看完整流程说明
                      </TooltipContent>
                    </Tooltip>
                  </TooltipProvider>
                </div>
                <select
                  value={settings.taskMode || 'full'}
                  onChange={(e) => onChange({ ...settings, taskMode: e.target.value as 'tag_only' | 'organize' | 'full' })}
                  className="h-7 px-2 text-xs rounded border bg-background focus:ring-1 focus:ring-primary"
                >
                  <option value="full">完整流程 (默认)</option>
                  <option value="tag_only">仅打标签 (Phase 1)</option>
                  <option value="organize">整理已标签 (Phase 2+3)</option>
                </select>
              </div>

              {/* 流程步骤卡片 */}
              <div className="mt-3 space-y-1">
                {settings.taskMode === 'full' && (
                  <>
                    <div className="flex items-center gap-2 text-xs flex-wrap">
                      <span className="px-2 py-1 bg-blue-500/20 text-blue-600 rounded font-medium">1. 扫描</span>
                      <span className="text-muted-foreground">→</span>
                      <span className="px-2 py-1 bg-purple-500/20 text-purple-600 rounded font-medium">2. AI分类</span>
                      <span className="text-muted-foreground">→</span>
                      <span className="px-2 py-1 bg-orange-500/20 text-orange-600 rounded font-medium">3. 规范化</span>
                      <span className="text-muted-foreground">→</span>
                      <span className="px-2 py-1 bg-green-500/20 text-green-600 rounded font-medium">4. 移动文件</span>
                    </div>
                    <p className="text-xs text-muted-foreground mt-1">
                      ✨ 自动合并冗余分类，推荐使用
                    </p>
                  </>
                )}
                {settings.taskMode === 'tag_only' && (
                  <>
                    <div className="flex items-center gap-2 text-xs">
                      <span className="px-2 py-1 bg-blue-500/20 text-blue-600 rounded font-medium">1. 扫描</span>
                      <span className="text-muted-foreground">→</span>
                      <span className="px-2 py-1 bg-purple-500/20 text-purple-600 rounded font-medium">2. AI分类</span>
                      <span className="text-muted-foreground">→</span>
                      <span className="px-2 py-1 bg-amber-500/20 text-amber-600 rounded font-medium">存入数据库</span>
                    </div>
                    <p className="text-xs text-muted-foreground mt-1">
                      ⚠️ 文件不会移动。完成后请使用 "整理已标签" 模式进行规范化整理。
                    </p>
                  </>
                )}
                {settings.taskMode === 'organize' && (
                  <>
                    <div className="flex items-center gap-2 text-xs">
                      <span className="px-2 py-1 bg-amber-500/20 text-amber-600 rounded font-medium">读取已标签</span>
                      <span className="text-muted-foreground">→</span>
                      <span className="px-2 py-1 bg-purple-500/20 text-purple-600 rounded font-medium">AI规范化</span>
                      <span className="text-muted-foreground">→</span>
                      <span className="px-2 py-1 bg-green-500/20 text-green-600 rounded font-medium">移动文件</span>
                    </div>
                    <p className="text-xs text-muted-foreground mt-1">
                      ✨ 自动合并冗余分类 (如 /vtuber 和 /动漫/vtuber)，避免重复文件夹。
                    </p>
                  </>
                )}
              </div>
            </div>

            {/* 处理参数 */}
            <AccordionItem value="processing" className="border rounded-lg px-3 mb-2">
              <AccordionTrigger className="text-xs py-2 hover:no-underline">
                <span className="flex items-center gap-2">
                  <Cog className="h-3.5 w-3.5 text-muted-foreground" />
                  处理参数
                  <button
                    type="button"
                    onClick={(e) => { e.stopPropagation(); setShowProcessingHelp(true); }}
                    className="h-4 w-4 rounded-full bg-primary/10 text-primary hover:bg-primary/20 flex items-center justify-center text-[10px] font-bold ml-1"
                  >
                    ?
                  </button>
                </span>
              </AccordionTrigger>
              <AccordionContent className="space-y-4 pt-2">
                {/* 批量处理数 */}
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <LabelWithTooltip tooltip="每次发送给 AI 的图片数量。提供一定的速度效率提升，对模型单次输入Token有一定要求，本地模型尽量调小。">
                      批量处理数
                    </LabelWithTooltip>
                    <span className="text-xs font-mono bg-muted px-1.5 py-0.5 rounded">{settings.batchSize}</span>
                  </div>
                  <Slider
                    value={[settings.batchSize]}
                    onValueChange={([value]) => onChange({ ...settings, batchSize: value })}
                    min={1}
                    max={72}
                    step={1}
                    className="w-full"
                  />
                </div>

                {/* 缩略图边长 */}
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <LabelWithTooltip tooltip="发送给 AI 的图片长边像素大小。太小会影响识别准确率，太大会增加 Token 消耗和网络延迟。">
                      缩略图边长
                    </LabelWithTooltip>
                    <span className="text-xs font-mono bg-muted px-1.5 py-0.5 rounded">{settings.thumbSize}px</span>
                  </div>
                  <Slider
                    value={[settings.thumbSize]}
                    onValueChange={([value]) => onChange({ ...settings, thumbSize: value })}
                    min={384}
                    max={1024}
                    step={64}
                    className="w-full"
                  />
                </div>

                {/* 子分类层级 */}
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <LabelWithTooltip tooltip="生成的文件夹层级深度。1层: 游戏/原神; 2层: 游戏/原神/角色名。层级越深分类越细，但更容易出错。">
                      子分类层级
                    </LabelWithTooltip>
                    <span className="text-xs font-mono bg-muted px-1.5 py-0.5 rounded">{settings.subcategoryDepth || 1} 层</span>
                  </div>
                  <Slider
                    value={[settings.subcategoryDepth || 1]}
                    onValueChange={([value]) => onChange({ ...settings, subcategoryDepth: value })}
                    min={1}
                    max={5}
                    step={1}
                    className="w-full"
                  />
                </div>

                {/* 规范化批次大小 */}
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <LabelWithTooltip tooltip="分类规范化时每批处理的分类数量。数值越大效果越好但 Token 消耗越多。建议根据模型上下文长度调整。">
                      规范化批次
                    </LabelWithTooltip>
                    <span className="text-xs font-mono bg-muted px-1.5 py-0.5 rounded">{settings.normBatchSize || 100}</span>
                  </div>
                  <Slider
                    value={[settings.normBatchSize || 100]}
                    onValueChange={([value]) => onChange({ ...settings, normBatchSize: value })}
                    min={25}
                    max={500}
                    step={25}
                    className="w-full"
                  />
                </div>
              </AccordionContent>
            </AccordionItem>

            {/* 输出选项 */}
            <AccordionItem value="output" className="border rounded-lg px-3 mb-2">
              <AccordionTrigger className="text-xs py-2 hover:no-underline">
                <span className="flex items-center gap-2">
                  <Folder className="h-3.5 w-3.5 text-muted-foreground" />
                  输出选项
                  <button
                    type="button"
                    onClick={(e) => { e.stopPropagation(); setShowOutputHelp(true); }}
                    className="h-4 w-4 rounded-full bg-primary/10 text-primary hover:bg-primary/20 flex items-center justify-center text-[10px] font-bold ml-1"
                  >
                    ?
                  </button>
                </span>
              </AccordionTrigger>
              <AccordionContent className="space-y-3 pt-2">
                {/* 相册根目录 - 仅在完整流程或整理模式下显示 */}
                {(settings.taskMode !== 'tag_only') && (
                  <div className="space-y-3">
                    <div className="space-y-2">
                      <LabelWithTooltip tooltip="存放分类后相册的根目录。文件将被复制或移动到此目录下的分类子文件夹中。">
                        相册根目录
                      </LabelWithTooltip>
                      <Input
                        placeholder="/Albums"
                        value={settings.albumsRoot}
                        onChange={(e) => onChange({ ...settings, albumsRoot: e.target.value })}
                        className="h-7 text-xs"
                      />
                    </div>

                    {/* 复制/移动选择 */}
                    <div className="space-y-2">
                      <LabelWithTooltip tooltip="复制：保留原文件，在目标位置创建副本。移动：将文件从原位置转移到目标位置，节省硬盘空间。">
                        文件操作方式
                      </LabelWithTooltip>
                      <div className="flex gap-2">
                        <button
                          type="button"
                          onClick={() => onChange({ ...settings, moveMode: 'copy' })}
                          className={`flex-1 px-3 py-1.5 text-xs rounded border transition-colors ${(settings.moveMode || 'copy') === 'copy'
                            ? 'bg-primary text-primary-foreground border-primary'
                            : 'bg-background hover:bg-muted border-input'
                            }`}
                        >
                          📋 复制
                        </button>
                        <button
                          type="button"
                          onClick={() => onChange({ ...settings, moveMode: 'move' })}
                          className={`flex-1 px-3 py-1.5 text-xs rounded border transition-colors ${settings.moveMode === 'move'
                            ? 'bg-primary text-primary-foreground border-primary'
                            : 'bg-background hover:bg-muted border-input'
                            }`}
                        >
                          ✂️ 移动
                        </button>
                      </div>
                      {settings.moveMode === 'move' && (
                        <p className="text-xs text-blue-600 bg-blue-500/10 p-2 rounded">
                          ℹ️ 移动模式：文件将从原位置转移到目标位置，不占用额外空间
                        </p>
                      )}
                    </div>
                  </div>
                )}
                {settings.taskMode === 'tag_only' && (
                  <p className="text-xs text-muted-foreground">
                    仅打标签模式下不需要配置输出目录
                  </p>
                )}

                {/* 生成 readme.md */}
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <Label htmlFor="generateReadme" className="text-xs cursor-pointer">
                      生成 readme.md
                    </Label>
                    <TooltipProvider delayDuration={300}>
                      <Tooltip>
                        <TooltipTrigger asChild>
                          <HelpCircle className="h-3 w-3 text-muted-foreground/60 cursor-help" />
                        </TooltipTrigger>
                        <TooltipContent side="right" className="text-xs max-w-xs">
                          <p>在每个分类文件夹中生成 readme.md，包含该目录下图片的列表和说明。适合 Alist 展示。</p>
                        </TooltipContent>
                      </Tooltip>
                    </TooltipProvider>
                  </div>
                  <Switch
                    id="generateReadme"
                    checked={settings.generateReadme}
                    onCheckedChange={(checked) => onChange({ ...settings, generateReadme: checked })}
                  />
                </div>

                {/* Sidecar */}
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <Label htmlFor="outputSidecar" className="text-xs cursor-pointer">
                      写 sidecar 元数据
                    </Label>
                    <TooltipProvider delayDuration={300}>
                      <Tooltip>
                        <TooltipTrigger asChild>
                          <HelpCircle className="h-3 w-3 text-muted-foreground/60 cursor-help" />
                        </TooltipTrigger>
                        <TooltipContent side="right" className="text-xs max-w-xs">
                          <p>在源图片同级目录下生成同名 .ai.json 文件，包含详细的 AI 识别信息。不会修改原始图片。</p>
                        </TooltipContent>
                      </Tooltip>
                    </TooltipProvider>
                  </div>
                  <Switch
                    id="outputSidecar"
                    checked={settings.outputSidecar}
                    onCheckedChange={(checked) => onChange({ ...settings, outputSidecar: checked })}
                  />
                </div>
              </AccordionContent>
            </AccordionItem>

            {/* 高级设置 */}
            <AccordionItem value="advanced" className="border rounded-lg px-3 mb-2">
              <AccordionTrigger className="text-xs py-2 hover:no-underline">
                <span className="flex items-center gap-2">
                  <Zap className="h-3.5 w-3.5 text-muted-foreground" />
                  高级设置
                  <button
                    type="button"
                    onClick={(e) => { e.stopPropagation(); setShowAdvancedHelp(true); }}
                    className="h-4 w-4 rounded-full bg-primary/10 text-primary hover:bg-primary/20 flex items-center justify-center text-[10px] font-bold ml-1"
                  >
                    ?
                  </button>
                </span>
              </AccordionTrigger>
              <AccordionContent className="space-y-3 pt-2">
                {/* 增量扫描 */}
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <Label htmlFor="skipProcessed" className="text-xs cursor-pointer">
                      增量扫描
                    </Label>
                    <TooltipProvider delayDuration={300}>
                      <Tooltip>
                        <TooltipTrigger asChild>
                          <HelpCircle className="h-3 w-3 text-muted-foreground/60 cursor-help" />
                        </TooltipTrigger>
                        <TooltipContent side="right" className="text-xs max-w-xs">
                          <p>自动检测已完成分类的图片并跳过，防止重复处理。适合中断后继续任务。</p>
                        </TooltipContent>
                      </Tooltip>
                    </TooltipProvider>
                  </div>
                  <Switch
                    id="skipProcessed"
                    checked={settings.skipProcessed !== false}
                    onCheckedChange={(checked) => onChange({ ...settings, skipProcessed: checked })}
                  />
                </div>

                {/* AI 并发数 (Unified) */}
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <LabelWithTooltip tooltip="同时向 AI 发送请求的线程数。数量越多速度越快，但对模型窗口大小 (Context Window) 或 API 速率限制 (Rate Limit) 要求更高。">
                      AI 并发数 / Concurrency
                    </LabelWithTooltip>
                    <span className="text-xs font-mono bg-muted px-1.5 py-0.5 rounded">{settings.concurrency || 3}</span>
                  </div>
                  <Slider
                    value={[settings.concurrency || 3]}
                    onValueChange={([value]) => onChange({ ...settings, concurrency: value })}
                    min={1}
                    max={60}
                    step={1}
                    className="w-full"
                  />
                </div>

                {/* 复制并发数 */}
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <LabelWithTooltip tooltip="本地文件复制或网络文件传输时的并发线程数。SSD/本地文件可选高，网络/AList 建议调低。">
                      I/O 复制并发
                    </LabelWithTooltip>
                    <span className="text-xs font-mono bg-muted px-1.5 py-0.5 rounded">{settings.copyConcurrency || 5}</span>
                  </div>
                  <Slider
                    value={[settings.copyConcurrency || 5]}
                    onValueChange={([value]) => onChange({ ...settings, copyConcurrency: value })}
                    min={1}
                    max={20}
                    step={1}
                    className="w-full"
                  />
                </div>

                {/* NSFW Threshold */}
                <div className="space-y-2">
                  <div className="flex items-center justify-between">
                    <LabelWithTooltip tooltip="定义 NSFW（敏感内容）的判定阈值。分数高于此值的图片将被标记为敏感并在相册中默认模糊。范围 0.0-1.0，值越小越严格 (例如 0.1 表示稍微敏感就模糊)。">
                      NSFW 判定阈值
                    </LabelWithTooltip>
                    <span className="text-xs font-mono bg-muted px-1.5 py-0.5 rounded">{(settings.nsfwThreshold ?? 0.7).toFixed(2)}</span>
                  </div>
                  <Slider
                    value={[settings.nsfwThreshold ?? 0.7]}
                    onValueChange={([value]) => onChange({ ...settings, nsfwThreshold: value })}
                    min={0.1}
                    max={1.0}
                    step={0.05}
                    className="w-full"
                  />
                </div>

                {/* 标签语言 */}
                <div className="space-y-1">
                  <LabelWithTooltip tooltip="指定 AI 输出标签和分类名称的语言。例如 'Chinese' 或 'English'。">
                    输出语言 (Prompt)
                  </LabelWithTooltip>
                  <Input
                    className="h-7 text-xs"
                    placeholder="Chinese, English, Japanese..."
                    value={settings.language || "Chinese"}
                    onChange={(e) => onChange({ ...settings, language: e.target.value })}
                  />
                </div>
              </AccordionContent>
            </AccordionItem>

            {/* AI 提示词 */}
            <AccordionItem value="prompt" className="border rounded-lg px-3">
              <AccordionTrigger className="text-xs py-2 hover:no-underline">
                <span className="flex items-center gap-2">
                  <FileText className="h-3.5 w-3.5 text-muted-foreground" />
                  AI 提示词
                </span>
              </AccordionTrigger>
              <AccordionContent className="space-y-3 pt-2">
                {/* Simple Input Fields - Synced with editor */}
                <div className="grid grid-cols-1 gap-2">
                  <div className="space-y-1">
                    <LabelWithTooltip tooltip="定义主要的分类类别，AI 会根据这里参考一级目录。">
                      主类别列表
                    </LabelWithTooltip>
                    <Input
                      className="h-7 text-xs"
                      placeholder="动漫、游戏、插画..."
                      value={categories}
                      onChange={(e) => updateInput('categories', e.target.value)}
                    />
                  </div>
                  <div className="space-y-1">
                    <LabelWithTooltip tooltip="给予 AI 一些常见子类别的提示，帮助其生成更准确的二级路径。">
                      子类别参考
                    </LabelWithTooltip>
                    <Input
                      className="h-7 text-xs"
                      placeholder="原神、崩坏..."
                      value={subcategoryHints}
                      onChange={(e) => updateInput('subcategoryHints', e.target.value)}
                    />
                  </div>
                  <div className="space-y-1">
                    <LabelWithTooltip tooltip="希望 AI 重点关注的标签类型，例如是否是 R18，或者画风描述。">
                      标签偏好
                    </LabelWithTooltip>
                    <Input
                      className="h-7 text-xs"
                      placeholder="角色名、画风..."
                      value={tagHints}
                      onChange={(e) => updateInput('tagHints', e.target.value)}
                    />
                  </div>
                </div>

                {/* Apply Button - Generates prompt from inputs */}
                <Button
                  size="sm"
                  variant="default"
                  className="w-full text-xs h-7"
                  onClick={handleApplyInputs}
                >
                  <Save className="h-3 w-3 mr-1" />
                  生成并应用提示词
                </Button>

                {/* Toggle advanced editor */}
                <Button
                  size="sm"
                  variant="ghost"
                  className="w-full text-xs h-6"
                  onClick={() => setShowPromptEditor(!showPromptEditor)}
                >
                  {showPromptEditor ? '隐藏高级编辑器' : '切换到高级模式 (直接编辑提示词)'}
                </Button>

                {showPromptEditor && (
                  <div className="space-y-2">
                    <Textarea
                      placeholder="自定义 AI 分类提示词..."
                      value={settings.customPrompt || defaultPrompt}
                      onChange={(e) => onChange({ ...settings, customPrompt: e.target.value === defaultPrompt ? undefined : e.target.value })}
                      className="text-xs font-mono min-h-[200px] resize-y"
                    />
                    <div className="flex gap-2">
                      <Button
                        variant="outline"
                        size="sm"
                        className="h-6 text-[10px] flex-1"
                        onClick={handleResetDefaults}
                      >
                        恢复默认
                      </Button>
                      {settings.customPrompt && (
                        <Button
                          variant="default"
                          size="sm"
                          className="h-6 text-[10px] flex-1"
                          onClick={() => {
                            toast({ title: '自定义提示词已保存' });
                          }}
                        >
                          <Save className="h-3 w-3 mr-1" />
                          保存修改
                        </Button>
                      )}
                    </div>
                    <p className="text-[10px] text-muted-foreground">
                      提示：使用 {'{language}'} 和 {'{subcategory_depth}'} 作为占位符，运行时会自动替换
                    </p>
                  </div>
                )}
              </AccordionContent>
            </AccordionItem>
          </Accordion>
        </CardContent>
      </Card>

      {/* 处理参数帮助弹窗 */}
      <Dialog open={showProcessingHelp} onOpenChange={setShowProcessingHelp}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle className="flex items-center gap-2">
              <Cog className="h-5 w-5" />
              处理参数说明
            </DialogTitle>
          </DialogHeader>
          <div className="space-y-3 mt-2">
            <div className="p-3 border rounded-lg">
              <p className="font-medium text-sm">批量处理数</p>
              <p className="text-xs text-muted-foreground mt-1">
                每次发送给 AI 的图片数量。数值越大处理越快，但单次请求的 Token 消耗也越高。建议 8-32。
              </p>
            </div>
            <div className="p-3 border rounded-lg">
              <p className="font-medium text-sm">缩略图边长</p>
              <p className="text-xs text-muted-foreground mt-1">
                发送给 AI 的图片最大尺寸。越大识别越准确，但速度越慢、Token 消耗越高。768px 是平衡点。
              </p>
            </div>
            <div className="p-3 border rounded-lg">
              <p className="font-medium text-sm">子分类层级</p>
              <p className="text-xs text-muted-foreground mt-1">
                生成的文件夹嵌套深度。1层: 游戏/原神，2层: 游戏/原神/角色名。层级越深分类越细，但更容易出错。
              </p>
            </div>
          </div>
        </DialogContent>
      </Dialog>

      {/* 输出选项帮助弹窗 */}
      <Dialog open={showOutputHelp} onOpenChange={setShowOutputHelp}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle className="flex items-center gap-2">
              <Folder className="h-5 w-5" />
              输出选项说明
            </DialogTitle>
          </DialogHeader>
          <div className="space-y-3 mt-2">
            <div className="p-3 border rounded-lg">
              <p className="font-medium text-sm">相册根目录</p>
              <p className="text-xs text-muted-foreground mt-1">
                整理后文件存放的根路径。最终结构: 相册根目录/分类/子分类/文件名
              </p>
            </div>
            <div className="p-3 border rounded-lg">
              <p className="font-medium text-sm">文件操作方式</p>
              <p className="text-xs text-muted-foreground mt-1">
                <strong>复制</strong>：保留原文件，创建副本到目标位置<br />
                <strong>移动</strong>：将文件转移到目标位置，节省硬盘空间
              </p>
            </div>
            <div className="p-3 border rounded-lg">
              <p className="font-medium text-sm">生成 readme.md</p>
              <p className="text-xs text-muted-foreground mt-1">
                在每个分类文件夹中生成说明文件，包含该分类的描述和统计信息。
              </p>
            </div>
          </div>
        </DialogContent>
      </Dialog>

      {/* 高级设置帮助弹窗 */}
      <Dialog open={showAdvancedHelp} onOpenChange={setShowAdvancedHelp}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle className="flex items-center gap-2">
              <Zap className="h-5 w-5" />
              高级设置说明
            </DialogTitle>
          </DialogHeader>
          <div className="space-y-3 mt-2">
            <div className="p-3 border rounded-lg">
              <p className="font-medium text-sm">增量扫描</p>
              <p className="text-xs text-muted-foreground mt-1">
                跳过已处理过的文件，只处理新增文件。适合多次运行同一目录。
              </p>
            </div>
            <div className="p-3 border rounded-lg">
              <p className="font-medium text-sm">AI 并发数</p>
              <p className="text-xs text-muted-foreground mt-1">
                同时发送给 AI 的请求数量。越高速度越快，但可能触发 API 限流。建议 3-5。
              </p>
            </div>
            <div className="p-3 border rounded-lg">
              <p className="font-medium text-sm">NSFW 阈值</p>
              <p className="text-xs text-muted-foreground mt-1">
                AI 判断为 NSFW 的置信度阈值。超过此值的图片会被标记并可能单独分类。
              </p>
            </div>
          </div>
        </DialogContent>
      </Dialog>

      {/* 帮助弹窗 */}
      <Dialog open={showHelp} onOpenChange={setShowHelp}>
        <DialogContent className="max-w-lg">
          <DialogHeader>
            <DialogTitle className="flex items-center gap-2">
              <HelpCircle className="h-5 w-5" />
              任务模式说明
            </DialogTitle>
            <DialogDescription>
              选择适合您需求的工作流程
            </DialogDescription>
          </DialogHeader>

          <div className="space-y-4 mt-2">
            {/* 完整流程 */}
            <div className="p-3 border-2 border-primary rounded-lg">
              <h4 className="font-medium text-sm mb-2">✨ 完整流程 (推荐)</h4>
              <div className="flex items-center gap-2 text-xs mb-2 flex-wrap">
                <span className="px-2 py-1 bg-blue-500/20 text-blue-600 rounded">扫描</span>
                <span>→</span>
                <span className="px-2 py-1 bg-purple-500/20 text-purple-600 rounded">AI分类</span>
                <span>→</span>
                <span className="px-2 py-1 bg-orange-500/20 text-orange-600 rounded">规范化</span>
                <span>→</span>
                <span className="px-2 py-1 bg-green-500/20 text-green-600 rounded">移动文件</span>
              </div>
              <p className="text-xs text-muted-foreground">
                自动合并冗余分类，避免重复文件夹。适合大多数场景。
              </p>
            </div>

            {/* 两轮模式 */}
            <div className="p-3 border rounded-lg bg-muted/30">
              <h4 className="font-medium text-sm mb-2">🔀 两轮模式 (灵活处理)</h4>

              <div className="space-y-3">
                <div>
                  <p className="text-xs font-medium mb-1">第一轮：仅打标签</p>
                  <div className="flex items-center gap-2 text-xs">
                    <span className="px-2 py-1 bg-blue-500/20 text-blue-600 rounded">扫描</span>
                    <span>→</span>
                    <span className="px-2 py-1 bg-purple-500/20 text-purple-600 rounded">AI分类</span>
                    <span>→</span>
                    <span className="px-2 py-1 bg-amber-500/20 text-amber-600 rounded">存DB</span>
                  </div>
                </div>

                <div>
                  <p className="text-xs font-medium mb-1">第二轮：整理已标签</p>
                  <div className="flex items-center gap-2 text-xs">
                    <span className="px-2 py-1 bg-amber-500/20 text-amber-600 rounded">读取</span>
                    <span>→</span>
                    <span className="px-2 py-1 bg-purple-500/20 text-purple-600 rounded">AI规范化</span>
                    <span>→</span>
                    <span className="px-2 py-1 bg-green-500/20 text-green-600 rounded">移动</span>
                  </div>
                </div>
              </div>

              <p className="text-xs text-muted-foreground mt-2">
                先体验 AI 标签效果，满意后再执行整理。适合需要预览确认的场景。
              </p>
            </div>

            <div className="text-xs text-muted-foreground bg-blue-500/10 p-2 rounded">
              💡 两轮模式可以灵活决定是否进行文件夹整理，第一步仅标注不移动。
            </div>
          </div>
        </DialogContent>
      </Dialog>
    </>
  );
}
