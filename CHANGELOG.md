# 更新记录

## [1.0.1](https://github.com/FallmoonXD/Bili-HDR10/releases/tag/v1.0.1)

- 换用粉色渐变底和白色屏幕、播放键、星芒图标。自适应图标和单色主题共用同一套轮廓。
- 同步更新项目封面。视频转换逻辑、适配范围和 LSPosed 作用域保持不变。

## [1.0.0](https://github.com/FallmoonXD/Bili-HDR10/releases/tag/v1.0.0)

首个公开版本。

- 在 B 站 Android 主进程识别杜比模式下的 BT.2020 HLG 有限范围硬解纹理。
- 使用 GPU 将 HLG 基础层映射为 10 位 PQ 输出，设置 ST 2086 静态元数据。
- 普通 SDR 视频沿用原播放器路径。窗口或着色器初始化失败时尝试恢复原渲染器。
- 提供图层检查脚本、32 色块验证工具与[实测结果](docs/verification.md)。

当前针对 Profile 8.4 的 HLG 兼容层，不应用杜比 RPU 动态元数据。
