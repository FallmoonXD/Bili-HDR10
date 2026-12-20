<p align="center">
  <img src="docs/assets/hero.svg" width="100%" alt="Bili HDR10 · HLG to PQ on Android">
</p>

<p align="center">
  <strong>Play compatible Dolby Vision Profile 8.4 videos in Bilibili using HDR10 output.</strong>
</p>

<p align="center">
  <a href="https://github.com/FallmoonXD/Bili-HDR10/releases/latest"><strong>Download APK</strong></a> &nbsp;·&nbsp;
  <a href="README.md">简体中文</a> &nbsp;·&nbsp;
  <a href="docs/verification.md">Tests</a> &nbsp;·&nbsp;
  <a href="#build">Build</a>
</p>

Bili HDR10 keeps the player's hardware HEVC decoder and converts its limited-range BT.2020 HLG base layer to a 10-bit PQ surface in real time. Comments and UI keep their own rendering paths.

> [!IMPORTANT]
> The module uses the HLG-compatible base layer. It does not apply Dolby Vision RPU dynamic metadata, add native Dolby Vision support, or unlock video quality tiers.

## Installation

1. Install the APK from [Releases](https://github.com/FallmoonXD/Bili-HDR10/releases/latest).
2. Enable **Bili HDR10** in LSPosed. The only target is `tv.danmaku.bili`.
3. Restart the Bilibili app and select **Dolby Vision** (杜比视界) on a compatible video. The quality menu identifies the source track.

There is no launcher icon or Android permission request. Disable the module and restart Bilibili to return to the stock path.

## Compatibility

| Component | Requirements and test environment |
| --- | --- |
| Android | 13 or newer. Tested on Android 16 / One UI 8.5. |
| Framework | libxposed API 102. Tested with LSPosed 2.2.3. |
| App | Bilibili mobile, 9.22.0 (9220300). The tested installation included third-party extensions. |
| Device | Galaxy S25 Ultra (SM-S9380, Adreno 830) with 10-bit BT.2020 PQ EGL support. |
| Input | Dolby Vision playback with a limited-range BT.2020 HLG decoder surface. Profile 8.4 was tested. |
| Output | RGB10_A2, ST 2084 PQ and ST 2086 static metadata. |

Profile 5, Profile 7 and non-HLG streams are outside the current scope. Other app versions, unmodified installations and other phones are unverified.

## Reproduce the checks

Play the [reference video](https://www.bilibili.com/video/av113898824998659/), connect ADB, and run the command below from this repository.

```bash
python verify/display_check.py --expect hdr
```

Look for a 10-bit video layer with dataspace `0x09c60000` and an active HDR display. The overlay may still use sRGB. The parser targets Samsung's SurfaceFlinger output format. For regular 4K SDR, use `--expect sdr`.

[Playback samples](docs/data/playback.json) were captured on the local build before the package rename. The public build's shader was retested on the same GPU. All [32 reference patches](docs/data/gpu.json) were within one 10-bit code value of an independent calculation. This measures the framebuffer. Panel brightness and physical color accuracy require separate measurements.

## Build

Install JDK 21, Android SDK Platform 37 and Build Tools 36.0.0. Set `ANDROID_HOME` and run `./gradlew :app:assembleDebug :app:lintRelease` (use `gradlew.bat` on Windows). The wrapper uses Gradle 9.5.1. A release build is unsigned unless both `BILIHDR10_KEYSTORE` and `BILIHDR10_STORE_PASSWORD` are present. The keystore alias is `bilihdr10`. Keep keys outside the working tree.

This is an independent project, unaffiliated with Bilibili, Dolby or Samsung.
