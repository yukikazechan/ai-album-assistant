# AI 相册助手（AI Album Assistant）

> 面向本地相册与 AList / OpenList 网盘的多策略智能分类、端侧离线视觉推理、本地防上云隐私分流、现代图像动图编解码、自动云同步与私密隐私空间管理应用（Android 客户端当前版本：`v3.0.9`）。

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

## 核心特性（Android `v3.0.9`）

### 1. 全格式相册浏览、全局 1:1 四向手势与高帧年度时间流引擎
- **全局 `HorizontalPager` 四向无缝手势与主题纯色快捷面板**：四大主页面（相册 / 搜索 / 任务 / 设置）常驻统一 `HorizontalPager`，全屏任意位置、底部悬浮胶囊、贴边药丸与快捷面板内均支持 **1:1 实时跟手横向滑切并展示完整中间过渡**；**上滑**底部胶囊 1:1 跟手拉起严格遵循当前 `MaterialTheme.colorScheme` 主题色板的场景快捷操作面板（零杂色渐变，按页面动态展示专属 6 宫格操作，相册切照片流/文件夹严格保留当前目录层级）；**下滑**收拢为边缘迷你胶囊；搜索页支持顶缘下拉唤出搜索栏，看图器（图片与视频全支持）同步支持左右 3D 视差弹簧翻页、无回弹下滑退场与上滑唤出 AI 详情面板。
- **双源无缝管理与云同步本地直读**：统一浏览本机存储与 AList / OpenList 网盘挂载，自动适配直链与签名访问；已同步的 `alist://` 媒体优先校验并直接读取本机原图/视频（含 1:1 ROI 放大分块与视频播放），看图器顶部展示「本地直读」提示，免重复耗费云端流量。
- **120Hz 双层连续 Morph 缩放与年度微缩画布**：彻底重构 `2 / 3 / 4 / 5 / 8 / 16` 列时间轴捏合缩放，采用双层同频缩放与 S 曲线交叉溶解舞台（双方向底层恒 `scale >= 1.0, alpha = 1.0` 零黑边零闪烁、帧前预置锚点索引零跳顶、单次手势连续跨多档与越界硅胶阻尼、全档位 Coil 与微缩内存池无缝打通）；8/16 列高密度年度视图采用**单节点 GPU Canvas 行合批引擎**（同屏 LayoutNode 减少 47 倍、18 MB `RGB_565` 正方形微缩内存池常驻 2,200+ 缩略图），单击逐级锚定放大并支持跨全库多年度「快速跳转时间」索引与按月折叠/展开。
- **格式小标签与云同步角标**：支持 `JPG / PNG / HEIC / WEBP / AVIF / JXL / GIF / MP4` 等格式胶囊（动图采用高亮区分色）及 OneDrive 风格云同步状态角标，可在相册菜单独立控制显隐。
- **现代图像与幻影坦克全链路支持**：内置原生 `libjxl`（`jxl-coder`）、`libavif/libheif`（`avif-coder`）与 Rust 解码核心，全链路支持 **JPEG XL (`.jxl`)、AVIF、HEIC/HEIF、WebP、GIF、PNG、JPEG**（含 200MP 大图中心优先分块、透明 PNG/AVIF 清晰无透底缩放与隐私空间 `.vault` 硬件高清解码）；看图器支持黑白画布切换与双层像素级幻影坦克自动识别。

### 2. AList / OpenList 自动云同步与大文件稳健传输
- **对标系统云相册的自动增量备份**：支持自定义云端备份根路径、按设备型号自动建目录、按原相册目录或按年月平铺、文件管理器风格相册目录树多选、同体积云端秒传去重与实时本机/云端占用统计。
- **双向 AI 标签同步与灵活拉回策略**：支持仅同步 AI 标签清单或拉回云端照片与标签（恢复原目录与原始时间戳）；支持独立配置「单文件上传体积上限」「拉回时包含/跳过视频」「仅拉回已勾选相册目录」「拉回单文件体积上限」与断点续传（HTTP `Range` `.part`）。
- **大文件上传稳定化与实时字节进度**：大于等于 `8 MB` 的文件自动强制走 `HTTP/1.1` 直传并关闭失效自动重试，按体积从小到大排序优先同步；单文件失败（含 HTTP 413 永久隔离与大文件冷却隔离）不再被新图反复带起，支持一键「重试失败项」；提供实时字节进度、实时速率（`MB/s`）与服务端异步转存百分比。

### 3. 进阶修图、动图引擎与精准体积预估
- **进阶标注与格式转换**：支持涂鸦、荧光笔、箭头、圆角方框、智能底纹文字与像素马赛克标注，支持自由裁剪、单图与整目录批量转码为 JXL / AVIF / WebP / JPEG / PNG。
- **转换前体积预估**：单图与批量转换均实时估算静态图与多帧动图（GIF / WebP / AVIF / JXL）的目标体积与节省比例，结合异步真实编码采样校准。
- **动图与视频转动图底层引擎（Rust SIMD + 帧间 AV1 + 脏区裁剪动态 JXL）**：实拍视频优先推荐真帧间预测动态 AVIF（`video/av01` MediaCodec，GOP 120~240、YUV 4:2:0）；录屏、UI、像素画与透明内容推荐 Rust 直连 `libjxl.so` 脏区裁剪动态 JXL 编码，集成边缘保持去噪与 Luma-SAD 动态抽帧。

### 4. 隐私空间相册化、原子安全入出舱与专职快速首筛
- **下拉直达私密相册与统一看图器**：相册顶部下拉并通过生物识别/系统凭据解锁进入隐私空间；复用原生时间轴/瀑布流与原生大图/视频查看器（开启 `FLAG_SECURE` 防截屏），完整保留并双向编辑分类、标签与 AI 描述。
- **写前落盘（Write-Ahead）与永久移出豁免**：入舱先校验私有安全舱完整落盘再更新索引，移出确认公有文件完整恢复后才清理副本并自动保真原始拍摄时间，同时加入永久移出豁免防止误回抓，并内置孤儿 `.vault` 文件自动找回。
- **隐私工作台与专职首筛**：同步首页敏感模糊阈值、细分临时显示时长与一键收回，支持 **4 档幻影坦克隐藏策略**，内置轻量 **Falconsai NSFW ViT-224** 端侧 ONNX 模型一键下载与最近 20 条首筛日志可视化。
- **本地 ONNX 防上云防火墙与重要文件分流**：在发往任意在线云端模型前，自动先用本地 **SigLIP 2 零样本**（身份证、护照、银行卡、合同公章、病历、发票账单、密码助记词及自定义关键词）与 **Falconsai NSFW ViT-224** 离线拦截，命中项可自动移入「隐私相册」或独立隔离相册（后续云端扫描自动跳过）或仅拦截不上云；并支持一键纯离线全相册分拣。

### 5. 四种 AI 运行策略与端侧离线视觉大模型
- **云端大模型精标**：支持 OpenAI Chat、OpenAI Responses、Google Gemini、Anthropic Claude，多配置组隔离与一键连通性自检。
- **决策极速（Gemini Decision 2 / OpenAI Decisions / TypeSafe Jev）与决策模型工坊**：默认支持 Google `gemini-decision-2` 零输出 Token 单次并行决策，常规打标顺带 0 额外请求输出美学出片分与废片清理信号；新增**决策模型工坊**，提供「智能选大片 / 壁纸」「智能找废片 / 清理」「自定义自然语言筛图与多路分桶」三大零训练极速能力。
- **智能两步分流**：Stage 1（决策或本地 ONNX）高速直出常规图，复杂类别自动交由大模型精标。
- **纯本地离线引擎**：
  - **ONNX Runtime**：支持断点续传下载 Google SigLIP 2（中英零样本）、WD14 v3、Camie Tagger v2 与 Falconsai NSFW 极速首筛模型。
  - **MNN 端侧视觉大模型**：内置 17 款官方 ModelScope / HuggingFace 多模态模型预设（Gemma 4、Qwen3.5 / Qwen3-VL / Qwen2.5-VL、MiniCPM-V、InternVL、FastVLM、LFM2-VL、SmolVLM），支持纯 MNN 或 `ONNX 初筛 + MNN 精标` 混合离线模式。

### 6. AI 相册助手、存储体检与脱敏备份
- **AI 相册助手（Function Calling 与 Skills）**：支持云端原生工具调用与本地 MNN ReAct 工具调用；只读巡检自动执行，写库与归档操作必须先生成计划预览卡并经用户确认。
- **存储仪表盘与脱敏备份**：分项计量数据库、模型与缓存体积并支持 `VACUUM` 物理回收（绝不删除原图）；JSON v2 备份默认剔除 API Key 与 AList 密码，支持 CSV 与 Markdown 报告导出。

## 目录结构

- `android/`：Android Kotlin + Jetpack Compose + Material 3 客户端工程（包名 `com.example.albumassistant`）
  - `android/app/`：Android 主应用模块
  - `android/rust-core/`：Rust 图像编解码、SIMD 缩放与动态 JXL 编码 JNI 核心
  - `android/native-mnn/`：MNN 端侧视觉大模型 JNI 封装与构建脚本
- `src/` / `backend/`：配套桌面 / Web 端前端（React + Vite）与后端（FastAPI）
- `THIRD_PARTY_NOTICES.md`：预编译原生库、第三方依赖与外部模型许可声明

## Android 构建与测试

### 1. 基础环境要求
- JDK 17、Android SDK（`compileSdk 34` / `minSdk 26`）
- 如需构建正式签名 Release APK，请先复制 `android/keystore.properties.example` 为 `android/keystore.properties` 并填入你的本地签名密钥配置（`keystore.properties` 与 `*.keystore` 均已加入 `.gitignore`，切勿提交至版本库）。

### 2. 编译与单元测试

```bash
cd android

# 运行全部 JVM 单元测试
./gradlew testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug

# 构建正式签名分 ABI Release APK（arm64-v8a / armeabi-v7a）
./gradlew assembleRelease
```

### 3. 可选：重新编译 Rust / MNN 原生库
仓库已预置构建好的 `jniLibs` 原生库，常规修改 Kotlin 代码无需重编。如需自行构建：
- **Rust 核心**：设置环境变量 `ANDROID_NDK_HOME` 后运行 `android/rust-core/build_android_rust.ps1`，或参考 `android/rust-core/.cargo/config.toml.example` 配置本地 Cargo 目标链接器。
- **MNN JNI**：准备 MNN 源码并设置 `ANDROID_NDK_HOME` 与 CMake/Ninja 路径后运行 `android/native-mnn/build_android_arm64.ps1`。

## 隐私与安全说明

- 应用无任何内置遥测或作者后端服务器：相册扫描、隐私空间、模糊防护与 ONNX / MNN 推理均完全在本地设备运行。
- 云端 AI 分类与 AList / OpenList 同步仅直连你自行配置的 API 地址与网盘服务器；脱敏备份默认自动剥离所有 API Key 与网盘密码。
- 本仓库与 Release APK 不包含任何第三方 AI 模型权重；用户按需从 Hugging Face / ModelScope 下载的模型须遵守其各自上游许可协议，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 开源协议（License）

Copyright © 2026 arikacips

本项目基于 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 开源发布。你可以自由使用、研究、修改和分发本项目，但任何基于本项目修改或衍生的公开发布版本均须同样以 GPL-3.0 协议开源并保留版权与许可声明。第三方组件及原生库许可声明请参阅 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
