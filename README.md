<p align="center">
  <img src="docs/assets/hero.svg" width="100%" alt="Bili HDR10 · 将哔哩哔哩的 HLG 视频实时映射到 10 位 BT.2020 PQ">
</p>

<p align="center">
  <strong>B 站杜比视界 8.4 → HDR10 实时转换</strong>
</p>

<p align="center">
  <a href="https://github.com/FallmoonXD/Bili-HDR10/releases/latest"><strong>下载 APK</strong></a> &nbsp;·&nbsp;
  <a href="docs/verification.md">实测与原理</a> &nbsp;·&nbsp;
  <a href="docs/build.md">构建</a> &nbsp;·&nbsp;
  <a href="README.en.md">English</a>
</p>

在 B 站选了「杜比视界」，屏幕却还在显示普通 SDR 画面？这个模块保留播放器的 HEVC 硬解，把兼容的 HLG 基础层实时转换成 **10 位 HDR10** 输出。播放器界面和弹幕仍走原来的显示路径。

> [!IMPORTANT]
> 需要片源有可用的 HLG 基础层，设备支持 HDR10 输出。模块不使用杜比动态元数据，不提供原生杜比视界，也不会解锁画质或会员权限。

## 安装

1. 从 [Releases](https://github.com/FallmoonXD/Bili-HDR10/releases/latest) 下载并安装 APK。
2. 在 LSPosed 里启用 **哔哩 HDR10**，作用域只选 **哔哩哔哩**（`tv.danmaku.bili`）。
3. 完全退出并重新打开 B 站，播放兼容视频，清晰度仍选 **杜比视界**。

模块没有桌面图标，不申请 Android 权限。需要停用时，在 LSPosed 中关闭模块并重启 B 站进程即可。

## 适用范围

| 项目 | 要求或实测环境 |
| --- | --- |
| Android | 最低 13，实测 Android 16 / One UI 8.5 |
| 框架 | 需要 libxposed API 102，实测 LSPosed 2.2.3 |
| 客户端 | 哔哩哔哩 Android 手机端 9.22.0（9220300） |
| 设备 | 实测 Galaxy S25 Ultra 国行版（SM-S9380），Adreno 830 |
| 片源 | 已验证杜比视界 Profile 8.4 的 BT.2020 HLG 有限范围基础层 |
| 输出 | 10 位 RGB、BT.2020、PQ、SMPTE ST 2086 静态元数据 |

播放器内部接口会随版本变化。其他机型、其他 B 站版本和无第三方扩展的原版客户端还需要更多验证。Profile 5、7 和不含 HLG 兼容层的片源不在当前适配范围。

## 如何确认生效

观察视频图层比观察亮度更可靠。用同一条 [影视飓风年度样片](https://www.bilibili.com/video/av113898824998659/) 切换清晰度，实测结果如下。

| 场景 | 视频图层 | 系统 HDR | 短时帧率 |
| --- | --- | :---: | ---: |
| 模块介入前的杜比视界 | 8 位 sRGB | 关 | — |
| 全屏杜比视界 | **10 位 BT.2020 PQ** | **开** | 30.04 fps |
| 切到普通 4K | 8 位 sRGB | 关 | 29.66 fps |
| 切回杜比视界 | **10 位 BT.2020 PQ** | **开** | 30.03 fps |
| 拖动进度并恢复播放 | **10 位 BT.2020 PQ** | **开** | 30.04 fps |

以上播放数据来自公开版改包名前的本地构建。公开版的着色器在同一台手机上复测了 32 个色块，10 位通道最大误差为 1 个码值。[查看测量方法和数据](docs/verification.md)

连接 ADB 后，在项目根目录运行以下命令。脚本适配实测机型的系统输出格式。

```bash
python verify/display_check.py --expect hdr
```

视频层应出现 `RGBA_1010102` 和 `0x09c60000`，同时系统报告 `display_hdr=true`。弹幕层仍可能显示为 8 位 sRGB。

## 常见问题

<details>
<summary>为什么清晰度菜单没有多出 HDR10？</summary>

菜单显示的是 B 站提供的源轨道。模块在解码后的渲染阶段转换，选择的仍是原来的杜比视界轨道。

</details>

<details>
<summary>启用后没有变化，或者画面异常怎么办？</summary>

先确认 LSPosed 的模块状态、作用域和视频类型。普通 4K 可能是 SDR。若播放器升级后出现异常，请停用模块并重启 B 站。反馈时附上机型、系统、客户端和框架版本、公开视频链接以及脱敏后的图层检测结果即可。

</details>

<details>
<summary>是否需要系统框架作用域？</summary>

只需要 `tv.danmaku.bili`。模块仅在播放器主进程运行，不需要勾选系统框架、系统界面或其他应用。

</details>

---

独立第三方项目，与哔哩哔哩、Dolby 和三星无隶属关系。
