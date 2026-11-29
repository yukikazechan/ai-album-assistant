import { useState } from 'react';
import { Server, Key, User, Eye, EyeOff, CheckCircle2, Loader2, HelpCircle } from 'lucide-react';
import { Input } from '@/components/ui/input';
import { Button } from '@/components/ui/button';
import { Label } from '@/components/ui/label';
import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from '@/components/ui/tooltip';
import { AListConfig as AListConfigType } from '@/api/types';

interface AListConfigProps {
  config: AListConfigType;
  onChange: (config: AListConfigType) => void;
  onTest: () => void;
  isConnected: boolean;
  isTesting: boolean;
}

// Helper for labels with tooltips
function LabelWithTooltip({ children, tooltip, className }: { children: React.ReactNode, tooltip: string, className?: string }) {
  return (
    <div className={`flex items-center gap-1.5 ${className}`}>
      <Label className="text-xs font-medium leading-none peer-disabled:cursor-not-allowed peer-disabled:opacity-70">{children}</Label>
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

export function AListConfig({ config, onChange, onTest, isConnected, isTesting }: AListConfigProps) {
  const [showToken, setShowToken] = useState(false);
  const [showPassword, setShowPassword] = useState(false);

  return (
    <Card>
      <CardHeader className="pb-3">
        <CardTitle className="text-sm font-medium flex items-center gap-2">
          <Server className="h-4 w-4" />
          AList 连接
        </CardTitle>
      </CardHeader>
      <CardContent className="space-y-4">
        {/* 数据源选择 */}
        <div className="space-y-2">
          <LabelWithTooltip tooltip="选择文件来源。AList 为远程网盘挂载模式，Local 为运行后端的服务器本地文件模式。">
            数据源模式
          </LabelWithTooltip>
          <RadioGroup
            value={config.source || 'alist'}
            onValueChange={(value: 'alist' | 'local') => onChange({ ...config, source: value })}
            className="flex gap-4"
          >
            <div className="flex items-center space-x-2">
              <RadioGroupItem value="alist" id="source-alist" />
              <Label htmlFor="source-alist" className="text-xs font-normal cursor-pointer">
                AList (云端/远程)
              </Label>
            </div>
            <div className="flex items-center space-x-2">
              <RadioGroupItem value="local" id="source-local" />
              <Label htmlFor="source-local" className="text-xs font-normal cursor-pointer">
                Local (本地文件)
              </Label>
            </div>
          </RadioGroup>
        </div>

        {(!config.source || config.source === 'alist') ? (
          <>
            {/* 服务器地址 */}
            <div className="space-y-2">
              <LabelWithTooltip tooltip="AList 的访问地址，包含 http/https 协议头。例如 https://alist.example.com">
                服务器地址
              </LabelWithTooltip>
              <Input
                id="serverUrl"
                placeholder="https://alist.example.com"
                value={config.serverUrl}
                onChange={(e) => onChange({ ...config, serverUrl: e.target.value })}
                className="h-9 text-sm"
              />
            </div>

            {/* 认证方式选择 */}
            <div className="space-y-2">
              <LabelWithTooltip tooltip="选择使用 API Token 还是用户名密码进行登录。推荐使用 Token 方式，权限控制更安全。">
                认证方式
              </LabelWithTooltip>
              <RadioGroup
                value={config.authType}
                onValueChange={(value: 'token' | 'password') => onChange({ ...config, authType: value })}
                className="flex gap-4"
              >
                <div className="flex items-center space-x-2">
                  <RadioGroupItem value="token" id="auth-token" />
                  <Label htmlFor="auth-token" className="text-xs font-normal cursor-pointer">
                    Token
                  </Label>
                </div>
                <div className="flex items-center space-x-2">
                  <RadioGroupItem value="password" id="auth-password" />
                  <Label htmlFor="auth-password" className="text-xs font-normal cursor-pointer">
                    用户名密码
                  </Label>
                </div>
              </RadioGroup>
            </div>

            {/* Token 输入 */}
            {config.authType === 'token' && (
              <div className="space-y-2">
                <LabelWithTooltip tooltip="AList 管理后台生成的 Token，用于 API 访问权限验证。">
                  <div className="flex items-center gap-1">
                    <Key className="h-3 w-3" />
                    Token
                  </div>
                </LabelWithTooltip>
                <div className="relative">
                  <Input
                    id="token"
                    type={showToken ? 'text' : 'password'}
                    placeholder="输入 AList Token"
                    value={config.token || ''}
                    onChange={(e) => onChange({ ...config, token: e.target.value })}
                    className="h-9 text-sm pr-9"
                  />
                  <button
                    type="button"
                    onClick={() => setShowToken(!showToken)}
                    className="absolute right-2 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground"
                  >
                    {showToken ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                  </button>
                </div>
              </div>
            )}

            {/* 用户名密码输入 */}
            {config.authType === 'password' && (
              <>
                <div className="space-y-2">
                  <Label htmlFor="username" className="text-xs flex items-center gap-1">
                    <User className="h-3 w-3" />
                    用户名
                  </Label>
                  <Input
                    id="username"
                    placeholder="输入用户名"
                    value={config.username || ''}
                    onChange={(e) => onChange({ ...config, username: e.target.value })}
                    className="h-9 text-sm"
                  />
                </div>
                <div className="space-y-2">
                  <Label htmlFor="password" className="text-xs">密码</Label>
                  <div className="relative">
                    <Input
                      id="password"
                      type={showPassword ? 'text' : 'password'}
                      placeholder="输入密码"
                      value={config.password || ''}
                      onChange={(e) => onChange({ ...config, password: e.target.value })}
                      className="h-9 text-sm pr-9"
                    />
                    <button
                      type="button"
                      onClick={() => setShowPassword(!showPassword)}
                      className="absolute right-2 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground"
                    >
                      {showPassword ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                    </button>
                  </div>
                </div>
              </>
            )}
          </>
        ) : (
          <div className="rounded-md bg-muted p-3 text-xs text-muted-foreground">
            <p>本地模式将直接读取运行后端的服务器文件系统。</p>
            <p className="mt-1">点击"连接测试"以确认后端服务可访问。</p>
          </div>
        )}

        {/* 测试连接按钮 */}
        <Button
          variant={isConnected ? 'outline' : 'default'}
          size="sm"
          className="w-full"
          onClick={onTest}
          disabled={isTesting}
        >
          {isTesting ? (
            <>
              <Loader2 className="h-4 w-4 mr-2 animate-spin" />
              测试中...
            </>
          ) : isConnected ? (
            <>
              <CheckCircle2 className="h-4 w-4 mr-2 text-green-500" />
              已连接
            </>
          ) : (
            '测试连接'
          )}
        </Button>
      </CardContent>
    </Card>
  );
}
