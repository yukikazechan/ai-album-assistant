# AI 相册助手（AI Album Assistant）

> 面向本地相册与 AList 网盘的多策略智能分类、端侧离线视觉推理、现代图像动图编解码与私密隐私空间管理应用（Android 客户端当前版本：`v3.0.1`）。

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

## 核心特性（Android `v3.0.1`）

### 1. 全格式相册浏览、可折叠时间轴与零抖动沉浸体验
- **双源无缝管理**：统一浏览本机存储与 AList 网盘挂载，自动适配直链与签名访问；全局防抖 MediaStore 监听与回前台静默刷新，拍照/截图/收图即时呈现。
- **极简视图、顺滑可折叠时间轴与目录专属沉浸**：无框「照片 / 文件夹」切换；时间轴支持带弹簧动效与迷你预览条的按月折叠/展开；首页照片流及任意文件夹/子文件夹均支持零抖动全屏沉浸（目录内支持「含子目录」一键展平与 2~5 列自适应防遮挡排版）。
- **现代图像与幻影坦克全链路支持**：内置原生 `libjxl`（`jxl-coder`）、`libavif/libheif`（`avif-coder`）与 Rust 解码核心，全链路支持 **JPEG XL (`.jxl`)、AVIF、HEIC/HEIF、WebP、GIF、PNG、JPEG**（含隐私空间 `.vault` 硬件高清解码）；看图器与搜索画报支持纯白/纯黑画布切换与幻影坦克自动识别。
- **无闪烁单 Pass AGSL 动效**：80ms 热缓存跳过与首帧同步渐变渲染，兼顾大图秒开流畅度与视觉观感。

### 2. 动图与视频转动图引擎（Rust SIMD + 帧间 AV1 + 脏区裁剪动态 JXL）
- **内容感知格式路由**：实拍视频优先推荐真帧间预测动态 AVIF（`video/av01` MediaCodec，GOP 120~240、YUV 4:2:0、CRF 收敛）；录屏、UI、像素画及带透明通道内容推荐动态 JXL。
- **Rust 直连 `libjxl.so` 脏区裁剪动态 JXL 编码**：支持 `have_crop` 脏区裁剪、`save_as_reference` 帧间参考、感知噪点稳定、动态质量收敛与高压缩率参数组合，显著降低动态 JXL 体积。
- **Rust 边缘保持去噪与智能抽帧**：集成边缘保持双边 GIF 去噪与 Luma-SAD 动态抽帧，兼顾画质与体积。

### 3. 隐私空间相册化、隐私工作台与专职快速首筛
- **下拉直达私密相册与完整元数据**：相册顶部下拉并通过生物识别/系统凭据验证进入隐私空间；主界面与首页统一为**时间轴 / 瀑布流**私密相册，完整保留并支持查看与编辑分类、标签及 AI 描述（同步持久化快照并受存储死链清理白名单保护），内置黑白底可切换全屏看图器与防截屏保护（`FLAG_SECURE`）。
- **双模式隔离与时间戳无损保真**：支持「彻底隐藏」与「占位替换」（幻影坦克自动压平保留安全白底表图），全程无损保真 `DATE_TAKEN / DATE_MODIFIED` 原始拍摄时间；锁定条目严格从自身首页相册与搜索画报隔离，临时显示或移出隐藏后立即按原拍摄时间精准归位。
- **隐私工作台精细控制与专职首筛**：统一同步首页敏感模糊阈值、细分临时显示时长（15 秒 ~ 15 分钟，支持一键收回）、支持 **4 档幻影坦克隐藏策略**（任一层敏感 / 全部隐藏 / 仅表图 / 不隐藏），内置专职轻量 **Falconsai NSFW ViT-224** 端侧 ONNX 首筛模型一键下载、模型自由切换及最近 20 条首筛耗时/判分可视化日志。

### 4. 四种 AI 运行策略与端侧离线视觉大模型
- **云端大模型精标**：支持 OpenAI Chat、OpenAI Responses、Google Gemini、Anthropic Claude，多配置组隔离与一键连通性自检。
- **决策极速（Decisions / TypeSafe Jev）**：零输出 Token 高速分类，支持共享中文标签词表、AI 一键生成专属词表，以及规范库安全分批合并与自动降级。
- **智能两步分流**：Stage 1（决策或本地 ONNX）高速直出常规图，复杂类别自动交由大模型精标，提供 1:1 批次对账与分流统计。
- **纯本地离线引擎**：
  - **ONNX Runtime**：支持断点续传下载 WD14 / Camie v2 / PixAI 标签模型。
  - **MNN 端侧视觉大模型**：支持下载或本地导入 Qwen3.5（0.8B / 2B）等端侧 VLM，支持纯 MNN 或 `ONNX 初筛 + MNN 精标` 混合离线模式。

### 5. AI 相册助手（Function Calling 与 Skills 技能）
- 支持 **OpenAI / Gemini / Claude 原生工具调用** 与 **本地 MNN 离线 ReAct 工具调用**，并内置零 API Key 快捷直达工具。
- **分级安全工具**：L1 只读查询（全库概览、目录巡检、多条件搜图、MD5 查重、存储与脏数据体检）自动执行；L2 / L3 写库与归档操作（批量打标、规范库合并、标签语言转换、批量改标、跨目录整理）必须先生成计划预览卡并经用户确认后执行。
- 内置常用技能模板并支持自定义技能持久化。

### 6. 存储空间仪表盘、分项清理与脱敏备份
- **存储仪表盘与分项清理（绝不删除原图）**：分类计量数据库、本地模型、图片及临时缓存体积；支持按需清理缓存、断点残留、死链与孤儿记录，并自动执行 WAL Checkpoint 与 `VACUUM` 物理回收数据库体积。
- **JSON v2 脱敏备份与导出**：默认剔除 API Key 与 AList 密码（恢复时自动保留本机已有密钥），支持智能合并与完全覆盖，向下兼容 v1 JSON 与 SQLite `.db` 备份；支持通过 SAF 导出 UTF-8 BOM **CSV** 与 **Markdown** 分析报告。

## 目录结构

- `android/`：Android Kotlin + Jetpack Compose + Material 3 客户端工程（包名 `com.example.albumassistant`）
  - `android/app/`：Android 主应用模块
  - `android/rust-core/`：Rust 图像编解码、SIMD 缩放与动态 JXL 编码 JNI 核心
  - `android/native-mnn/`：MNN 端侧视觉大模型 JNI 封装与构建脚本
- `src/` / `backend/`：配套桌面 / Web 端前端（React + Vite）与后端（FastAPI）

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

## 开源协议（License）

Copyright © 2026 arikacips

本项目基于 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 开源发布。你可以自由使用、研究、修改和分发本项目，但任何基于本项目修改或衍生的公开发布版本均须同样以 GPL-3.0 协议开源并保留版权与许可声明。详情请参阅 [LICENSE](LICENSE)。
