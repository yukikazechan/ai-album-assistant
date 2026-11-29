import { useState, useCallback, useRef, useEffect } from 'react';
import { Bot, Eye, EyeOff, ChevronDown, ChevronUp, RefreshCw, HelpCircle } from 'lucide-react';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from '@/components/ui/tooltip';
import { ModelConfig as ModelConfigType } from '@/api/types';
import { fetchModelsFromAPI, type AvailableModel } from '@/api/backendApi';
import { toast } from '@/hooks/use-toast';

interface ModelConfigProps {
  config: ModelConfigType;
  onChange: (config: ModelConfigType) => void;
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

export function ModelConfig({ config, onChange }: ModelConfigProps) {
  const [showApiKey, setShowApiKey] = useState(false);
  const [showHeaders, setShowHeaders] = useState(false);
  const [availableModels, setAvailableModels] = useState<AvailableModel[]>([]);
  const [isLoading, setIsLoading] = useState(false);

  // Independent configuration cache
  const configCache = useRef<{
    openai: { baseUrl: string; apiKey: string };
    gemini: { baseUrl: string; apiKey: string };
  }>({
    openai: { baseUrl: 'https://api.openai.com/v1', apiKey: '' },
    gemini: { baseUrl: 'https://generativelanguage.googleapis.com', apiKey: '' }
  });

  // Sync cache with incoming config when it loads
  useEffect(() => {
    if (config.provider === 'gemini') {
      if (config.baseUrl) configCache.current.gemini.baseUrl = config.baseUrl;
      if (config.apiKey) configCache.current.gemini.apiKey = config.apiKey;
    } else {
      // Default or OpenAI
      if (config.baseUrl) configCache.current.openai.baseUrl = config.baseUrl;
      if (config.apiKey) configCache.current.openai.apiKey = config.apiKey;
    }
  }, [config.baseUrl, config.apiKey, config.provider]);

  // Update cache when provider changes or baseUrl changes
  // We handle this in the change handlers.

  // 从 API 获取模型列表
  const loadModelsFromAPI = useCallback(async () => {
    if (!config.baseUrl || !config.apiKey) {
      toast({
        title: '请先填写 Base URL 和 API Key',
        variant: 'destructive'
      });
      return;
    }

    setIsLoading(true);
    const models = await fetchModelsFromAPI(config.baseUrl, config.apiKey);

    if (models.length > 0) {
      setAvailableModels(models);
      toast({
        title: '获取模型列表成功',
        description: `共 ${models.length} 个模型`
      });
    } else {
      toast({
        title: '获取模型列表失败',
        description: '请检查 Base URL 和 API Key',
        variant: 'destructive'
      });
    }

    setIsLoading(false);
  }, [config.baseUrl, config.apiKey]);



  return (
    <Card>
      <CardHeader className="pb-3">
        <CardTitle className="text-sm font-medium flex items-center gap-2">
          <Bot className="h-4 w-4" />
          AI 模型配置
        </CardTitle>
      </CardHeader>
      <CardContent className="space-y-4">
        {/* Provider Selection */}
        <div className="space-y-2">
          <LabelWithTooltip tooltip="选择要使用的 AI 服务提供商。OpenAI Compatible 支持大多数设计OpenAI格式兼容的提供商和本地运行。Gemini Native 专为 Google 官方原生设计。">
            接口类型 / Provider
          </LabelWithTooltip>
          <Select
            value={config.provider || 'openai'}
            onValueChange={(value: 'openai' | 'gemini') => {
              const oldProvider = config.provider || 'openai';
              // Save current URL and Key to old provider cache
              if (oldProvider === 'openai') {
                configCache.current.openai.baseUrl = config.baseUrl;
                configCache.current.openai.apiKey = config.apiKey;
              } else {
                configCache.current.gemini.baseUrl = config.baseUrl;
                configCache.current.gemini.apiKey = config.apiKey;
              }

              const updates: Partial<ModelConfigType> = { provider: value };
              // Restore URL and Key from new provider cache
              if (value === 'gemini') {
                updates.baseUrl = configCache.current.gemini.baseUrl || 'https://generativelanguage.googleapis.com';
                updates.apiKey = configCache.current.gemini.apiKey || '';
              } else {
                updates.baseUrl = configCache.current.openai.baseUrl || 'https://api.openai.com/v1';
                updates.apiKey = configCache.current.openai.apiKey || '';
              }
              onChange({ ...config, ...updates });
            }}
          >
            <SelectTrigger className="h-9 text-sm">
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              <SelectItem value="openai">OpenAI Compatible (OpenAI兼容API)</SelectItem>
              <SelectItem value="gemini">Gemini Native (Google)</SelectItem>
            </SelectContent>
          </Select>
        </div>

        {/* Base URL */}
        <div className="space-y-2">
          <LabelWithTooltip tooltip="API 服务的接口地址。官方 OpenAI 为 https://api.openai.com/v1。如果是中转或本地模型，请填写入点地址。">
            Base URL
          </LabelWithTooltip>
          <Input
            id="baseUrl"
            placeholder={config.provider === 'gemini' ? 'https://generativelanguage.googleapis.com' : 'https://api.openai.com/v1'}
            value={config.baseUrl}
            onChange={(e) => {
              const newVal = e.target.value;
              const currentProvider = config.provider || 'openai';
              if (currentProvider === 'openai') {
                configCache.current.openai.baseUrl = newVal;
              } else {
                configCache.current.gemini.baseUrl = newVal;
              }
              onChange({ ...config, baseUrl: newVal });
            }}
            className="h-9 text-sm"
          />
        </div>

        {/* API Key */}
        <div className="space-y-2">
          <LabelWithTooltip tooltip="用于身份验证的密钥 (sk-...)。请妥善保管，不要泄露。">
            API Key
          </LabelWithTooltip>
          <div className="relative">
            <Input
              id="apiKey"
              type={showApiKey ? 'text' : 'password'}
              placeholder="sk-..."
              value={config.apiKey}
              onChange={(e) => {
                const newVal = e.target.value;
                const currentProvider = config.provider || 'openai';
                if (currentProvider === 'openai') {
                  configCache.current.openai.apiKey = newVal;
                } else {
                  configCache.current.gemini.apiKey = newVal;
                }
                onChange({ ...config, apiKey: newVal });
              }}
              className="h-9 text-sm pr-9"
            />
            <button
              type="button"
              onClick={() => setShowApiKey(!showApiKey)}
              className="absolute right-2 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground"
            >
              {showApiKey ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
            </button>
          </div>
        </div>

        {/* Model Selection */}
        <div className="space-y-2">
          <div className="flex items-center justify-between">
            <LabelWithTooltip tooltip="指定要调用的模型 ID，如 gpt-4o, gemini-1.5-pro。点击“获取模型”可尝试自动列出可用模型。">
              模型名称
            </LabelWithTooltip>
            <Button
              variant="outline"
              size="sm"
              className="h-6 px-2 text-xs"
              onClick={loadModelsFromAPI}
              disabled={isLoading}
            >
              <RefreshCw className={`h-3 w-3 mr-1 ${isLoading ? 'animate-spin' : ''}`} />
              获取模型
            </Button>
          </div>

          {availableModels.length > 0 ? (
            <Select
              value={config.model}
              onValueChange={(value) => onChange({ ...config, model: value })}
            >
              <SelectTrigger className="h-9 text-sm">
                <SelectValue placeholder="选择模型" />
              </SelectTrigger>
              <SelectContent>
                {availableModels.map((model) => (
                  <SelectItem key={model.id} value={model.id}>
                    <span>{model.name}</span>
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          ) : (
            <Input
              id="model"
              placeholder={config.provider === 'gemini' ? "gemini-1.5-flash" : "输入模型名称，如 gpt-4o"}
              value={config.model}
              onChange={(e) => onChange({ ...config, model: e.target.value })}
              className="h-9 text-sm"
            />
          )}
        </div>

        {/* 可选 Headers */}
        <Collapsible open={showHeaders} onOpenChange={setShowHeaders}>
          <CollapsibleTrigger className="flex items-center gap-1 text-xs text-muted-foreground hover:text-foreground">
            {showHeaders ? <ChevronUp className="h-3 w-3" /> : <ChevronDown className="h-3 w-3" />}
            自定义 Headers (可选)
          </CollapsibleTrigger>
          <CollapsibleContent className="pt-2">
            <Textarea
              placeholder='{"X-Custom-Header": "value"}'
              value={config.customHeaders ? JSON.stringify(config.customHeaders, null, 2) : ''}
              onChange={(e) => {
                try {
                  const parsed = JSON.parse(e.target.value);
                  onChange({ ...config, customHeaders: parsed });
                } catch {
                  // Keep typing
                }
              }}
              className="text-xs font-mono min-h-[80px]"
            />
          </CollapsibleContent>
        </Collapsible>
      </CardContent>
    </Card>
  );
}
