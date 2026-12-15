# StarRear

小米 17 Pro 背屏（`HyperOS 3` / `Android 15`，`com.xiaomi.subscreencenter`）基于Lsposed的原生 OpenGL ES 2.0 Live2D 桌宠与音乐壁纸模块。

<p align="center">
  <img src="docs/images/starrear-promo.webp" alt="StarRear 背屏实机宣传演示（双击点亮 / 拖动点按互动 / 音乐封面歌词律动 / 低功耗 AOD）" width="560" />
</p>

## 核心特点

- **零 Root 按需跨进程加载**：完全移除 `su` 权限依赖。宿主进程通过 `RearConfigProvider` 按需拉取当前角色、语音与背景资源，仅缓存正在使用的素材（约 10–20 MB），不再重复复制整个 GB 级资源包。
- **无需 `.mtz` 通用接管官方表盘**：同时支持接管 `WebViewScreenElement` 与系统原生 `MamlView`（如官方「团团」等背屏表盘），直接替换宿主表盘渲染层，开箱即用。
- **原生 OpenGL ES 2.0 零 WebView 开销**：以自驱动 `RearGlTextureView` 替代 WebView 方案，配合每帧异常隔离与 EGL 恢复机制，画质清晰且长期运行稳定。
- **4 档动态帧率与低功耗 AOD**：在 `ACTIVE` / `IDLE` / `AOD` / `PAUSED` 状态间平滑切换，结合静态 FBO 角色快照缓存（`CharacterSnapshot`）降低息屏显示功耗。
- **音乐壁纸、同步歌词与音频律动**：通过 `NotificationListenerService` 捕获播放信息；专辑封面使用独立线程极速落盘并模糊渲染，叠加双行同步 LRC 歌词、28 段频谱波浪与非线性高 BPM 律动。
- **设备端离线物理烘焙**：内置 `PhysicsBaker` + `PartialBakeLut`，支持按服装离线烘焙物理轨迹，运行时几乎不消耗 CPU 物理算力。
- **零拷贝主屏镜像预览**：设置页顶部直接镜像宿主 EGL 画面，支持拖拽缩放构图、点击互动、实时切换角色/背景/模式。
- **智能 `.zip` 导入与开箱引导**：支持 30,000 文件 / 4 GB 级大包流式解压与实时进度条；内置 LSPosed 激活心跳检测、作用域配置引导及一键跳转 `com.xiaomi.subscreencenter` 强行停止界面。

## 架构概览

```mermaid
flowchart LR
    UI["SettingsActivity\n(主屏设置 + 实时镜像预览)"] -->|配置 & 按需资源 IPC| CP["RearConfigProvider\n(0-Root 跨进程供应)"]
    MS["MusicMonitorService\n(通知监听 + LRC + 独立封面线程)"] -->|状态同步| CP
    CP --> MOD["StarRearModule\n(LSPosed Hook MamlView / WebView)"]
    MOD --> GL["RearGlTextureView\n(独立 EGL 渲染线程)"]
    GL --> REN["Live2dSceneRenderer\n(背景 + 歌词 + 频谱 + Cubism 4 角色)"]
    REN -->|零拷贝共享 Surface| UI
```

## 环境要求

- 带背屏的小米设备（已测试小米 17 Pro，`HyperOS 3` / `Android 15`，`com.xiaomi.subscreencenter`）
- LSPosed 框架（作用域勾选 `com.xiaomi.subscreencenter`；**不需要**授予 StarRear Root 权限）
- 如需背屏音乐壁纸与歌词：在系统设置中授予 **通知使用权**，并将 StarRear 设为 **无限制** 后台省电策略以确保息屏即时响应

## 使用流程

1. 安装 `dist/StarRear-*.apk`。
2. 在 LSPosed 中启用 **StarRear** 模块并勾选作用域 `com.xiaomi.subscreencenter`。
3. 打开 **StarRear**，点击 **导入角色 / 资源包 (.zip)** 导入资源包。
4. 在应用内点击 **重启背屏服务（强行停止）**，点亮背屏即可自动接管当前表盘。

## 从源码构建

1. 从 Live2D 官网下载 **Cubism SDK for Java (5-r.5)** 并放置到：
   ```text
   sdk/CubismSdkForJava-5-r.5/
   ├── Core/android/Live2DCubismCore.aar
   └── Framework/framework/src/main/java/...
   ```
   本工作区使用已加入视口裁剪和 GL 状态缓存的定制 Framework。恢复到本轮优化前的定制版时，在工程根目录执行 `git apply --check cubism-rear.patch`，检查通过后执行 `git apply cubism-rear.patch`。用 `git apply --reverse --check cubism-rear.patch` 可确认补丁已生效。补丁仅包含本轮增量，官方原版缺少此前的定制接口。
   动作模块另需 `cubism-motion.patch`，可用相同方式检查和应用。安装 Android NDK 28.0.13004108、Rust 稳定版和 `rustup target add aarch64-linux-android`。首次离线构建前运行 `cargo fetch --locked --manifest-path native/Cargo.toml`，Gradle 会编译并打包 arm64 动作库。
2. *(可选)* 复制 `keystore.properties.example` 为 `keystore.properties` 配置正式签名。
3. 执行构建脚本：
   ```powershell
   # 离线 Debug 构建
   .\build.ps1 -Offline

   # Release 构建
   .\build.ps1 -Release
   ```

## Rust 动作与 Core 对照

应用保留官方 Cubism Core 用于模型初始化和首帧对照。另需应用 `cubism-mesh.patch`。普通模型通过首帧顶点、透明度、颜色与排序校验后使用本地 Mocari 更新网格，含离屏节点的模型、校验失败或运行异常时继续使用官方 Core。Rust 在每个动作加载时接收连续的曲线数据，播放时每个活动动作只需一次 JNI 调用。非受限贝塞尔曲线、退化时间段或原生库不可用时沿用 SDK 求值。每份已编译动作额外缓存每条曲线 16 字节、每段 28 字节，随动作一起释放。

在工程根目录运行 `cargo test --manifest-path native/Cargo.toml`。Debug 构建后，设置 JDK 21 的 `JAVA_HOME`，执行 `./checks/motion.ps1` 在手机上对照两套内置动作。测试会临时推送 APK 和动作文件，使用独立的 Android 运行时进程，无需安装。

[Mocari 优化实验](checks/core/README.md) 同时保留 crates.io 的原版和本地修改版，用于桌面模型回归与 Android 真机三方对照。应用只链接本地修改版，原版仅供测试。

## 资源包目录结构（`.zip`）

```text
rear-native/
├── characters/<character-id>/
│   ├── character.json
│   └── ... (.moc3, .model3.json, textures, motions, expressions)
├── voices/
└── backgrounds/
```

更多源码入口与维护约定见 [CONTEXT.md](CONTEXT.md)。
