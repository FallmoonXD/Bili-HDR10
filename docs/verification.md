# 播放链路与实测

[项目首页](../README.md) · [图层数据](data/playback.json) · [色块数据](data/gpu.json) · [构建和复测](build.md)

## 为什么需要转换

测试视频《【杜比视界】你的设备能撑住吗？影视飓风年度样片》的清晰度 126 轨道为 3840 × 2160、HEVC Main 10、约 30 fps。轨道头给出的 `dv_profile=8`、`dv_bl_signal_compatibility_id=4`、`rpu_present_flag=1` 和 `el_present_flag=0` 表明它包含 HLG 兼容基础层与杜比动态元数据。可参阅 [Dolby 对 Profile 8.4 的说明](https://professionalsupport.dolby.com/s/article/A-Guide-to-Dolby-Vision-on-iOS-From-Capture-to-Playback)。

在实测的国行 Galaxy S25 Ultra 上，高通解码器已经输出 10 位 HLG。播放器最初送到 Android 合成器的视频图层为 8 位 sRGB，三星的 HDR 图层检测为关闭。转换发生在解码后的渲染阶段。

| 阶段 | 信号与判定 |
| --- | --- |
| 解码 | 保留 `c2.qti.hevc.decoder.low_latency` 硬件解码器 |
| 识别 | 外部渲染器处于杜比模式，输入是硬解码纹理，当前帧的 [DataSpace](https://developer.android.com/reference/android/graphics/SurfaceTexture#getDataSpace()) 为 `0x12060000` |
| 转换 | HLG 逆 OETF → 场景线性 RGB → HLG OOTF → PQ 编码 |
| 显示 | RGB10_A2 中间帧缓冲 → 10 位 EGL 窗口 → BT.2020 PQ 视频图层 |

[Entry.java](../app/src/main/java/io/github/fallmoonxd/bilihdr10/Entry.java) 在播放器渲染线程检查输入与窗口，只有匹配时才启用转换。它根据帧的实际色彩信息做判断，不会把任意杜比轨道强行标成 PQ。窗口或着色器不可用时会尝试退回播放器原路径。

[PqShader.java](../app/src/main/java/io/github/fallmoonxd/bilihdr10/PqShader.java) 使用 BT.2020 亮度系数，参考峰值 1,000 cd/m²、系统伽马 1.2、黑位 0，转换参考 [ITU-R BT.2390 第 7 节图 29](https://www.itu.int/dms_pub/itu-r/opb/rep/R-REP-BT.2390-6-2019-PDF-E.pdf#page=37)。输出使用 D65 白点和 [EGL ST 2086 静态元数据](https://registry.khronos.org/EGL/extensions/EXT/EGL_EXT_surface_SMPTE2086_metadata.txt)。这里的 1,000 cd/m² 是转换参考条件，不能当作屏幕实测峰值。模块没有填入未测量的 MaxCLL 或 MaxFALL。

## 播放实测

本地 1.0.0 验证构建使用 B 站 9.22.0 和 LSPosed 2.2.3。实测客户端含第三方扩展，未在未改动的官方客户端上重复整套测试。公开版更换了模块包名、签名和图标，核心转换逻辑保持一致。公开版着色器独立复测见下节。

| 同一视频的操作 | 视频层 | 系统检测 | 样本帧数 | 帧间隔中位数 |
| --- | --- | --- | ---: | ---: |
| 进入全屏杜比视界 | 10 位 PQ | HDR | 63 | 33.292 ms |
| 切换到普通 4K | 8 位 sRGB | SDR | 60 | 33.295 ms |
| 再切回杜比视界 | 10 位 PQ | HDR | 63 | 33.296 ms |
| 暂停，跳转后恢复 | 10 位 PQ | HDR | 64 | 33.293 ms |

视频层的 `RGBA_1010102_UBWC` 和 `0x09c60000` 对应 10 位 BT.2020 PQ。另一层的 `RGBA_8888_UBWC` 和 `0x08810000` 对应 sRGB。判断是否生效时观察视频图层，不能只看弹幕的刷新率或屏幕亮度。这些结果是短窗口采样，没有覆盖所有分辨率、帧率或长时间负载。

## 转换精度

![HLG 到 PQ 的灰阶响应和 32 个色块的最大通道误差](assets/measurement.svg)

[测试脚本](../verify/chart.py) 生成 16 个灰阶和 16 个彩色色块，编码成无损 HEVC Main 10。先对比软件解码得到的 YUV 与编码前数据，再由[设备端探针](../verify/Probe.java)使用高通硬解和公开版的实际着色器，将结果渲染到 10 位帧缓冲。每个色块读取中心像素，与独立计算的 PQ 参考值逐通道比较。

32 个色块中有 26 个完全一致，另 6 个的最大通道误差均为 1 个码值。该测试验证的是解码和渲染的数值路径，未包含屏幕面板的色准、环境光调节或最终显示映射。
