# 构建和复测

[项目首页](../README.md) · [转换原理与测量](verification.md)

## 构建环境

仓库提供 Gradle Wrapper。开发时使用 JDK 21、Gradle 9.5.1、Android Gradle Plugin 9.2.1、Android SDK Platform 37、Build Tools 36.0.0 及 libxposed API 102。源码使用 Java 17 语法。

1. 安装 JDK 和 Android SDK。设置 `ANDROID_HOME`，也可以在项目根目录创建仅限本机使用的 `local.properties` 并指定 `sdk.dir`。
2. 在根目录运行下列命令。

```bash
# macOS / Linux
./gradlew :app:assembleDebug :app:lintRelease

# Windows PowerShell
.\gradlew.bat :app:assembleDebug :app:lintRelease
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。公开版包名为 `io.github.fallmoonxd.bilihdr10`。本机自行签名的包通常无法直接覆盖 Releases 中的同名应用。

## Release 签名

`assembleRelease` 默认生成未签名包。需要自签时，构建环境需提供以下两个变量。

| 变量 | 内容 |
| --- | --- |
| `BILIHDR10_KEYSTORE` | 签名库绝对路径，别名为 `bilihdr10` |
| `BILIHDR10_STORE_PASSWORD` | 签名库口令和同密码的密钥口令 |

将密钥放在仓库外。不要将密码写入 Gradle 文件或提交到 Git。配置好后运行 `./gradlew :app:assembleRelease :app:lintRelease`。

使用 `python verify/check_apk.py 路径/文件.apk` 核对 APK 内的 Xposed 入口、API 版本和静态作用域。该脚本只需 Python 标准库。签名需另用 Android Build Tools 的 `apksigner verify --print-certs` 检查。

## 观察真实播放图层

连接已授权 USB 调试的手机，在前台播放兼容视频。需要 Python 3 和已在 PATH 中的 ADB。脚本只读取图层、解码器、版本与模块日志，不执行点击或修改配置。

```bash
python verify/display_check.py --expect hdr
python verify/display_check.py --expect sdr
```

分别在杜比视界轨道和普通 SDR 轨道播放稳定后运行。多台设备同时连接时增加 `--serial`。可用 `--output` 指定 JSON 输出文件。脚本针对实测固件的 SurfaceFlinger 文本格式，退出码 2 表示这次采样未满足所选条件。

- HDR 需同时匹配视频层中的 10 位 BT.2020 PQ 和系统的 HDR 检测。
- SDR 需同时匹配 8 位 sRGB、系统 HDR 检测关闭，且不再出现 B 站的 HDR10 视频层。
- `recent_process_log_not_current_frame` 可能含有切换画质之前的日志。它不能单独证明当前帧在输出 HDR。
- 某些机型的系统输出格式不同，脚本无法识别时请保留脱敏后的关键字段。不要上传完整的设备日志、账号信息或播放地址中的授权参数。

## 校验颜色转换

不连接手机也可以复算仓库里的实测样本。

```bash
python verify/chart.py --compare docs/data/gpu.json
```

在测试设备上重跑整条颜色验证链路使用 PowerShell 7、ADB、Python、带 libx265 的 FFmpeg 和上面列出的构建环境。先运行 `assembleRelease`，然后执行下列命令。

```powershell
.\verify\run-chart.ps1
```

脚本编译 [Probe.java](../verify/Probe.java)，使用**同一份编译后的 PqShader**。它临时推送测试程序和合成片到手机，执行后清理这两个文件。测试不需要安装模块或登录 B 站。读回结果保存在本机的 `build/pq-verify/gpu.json`。探针指定了测试机的 `c2.qti.hevc.decoder.low_latency`，其他 SoC 需先核对对应的硬解名称与 10 位 EGL 能力。

对照脚本以最大通道误差超过 4 个码值为失败条件。本次实测最大误差为 1。
