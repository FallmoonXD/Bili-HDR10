"""Read Bilibili's live display evidence over ADB. Does not interact with the player."""

import argparse
import json
import pathlib
import re
import shlex
import statistics
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--serial")
parser.add_argument("--output", type=pathlib.Path)
parser.add_argument("--expect", choices=["hdr", "sdr"])
args = parser.parse_args()
adb = ["adb"] + (["-s", args.serial] if args.serial else [])


def sh(cmd):
    return (
        subprocess.check_output([*adb, "shell", cmd], timeout=15)
        .decode("utf8", "replace")
        .replace("\r", "")
        .strip()
    )


def first(rx, data):
    m = re.search(rx, data)
    return m[1] if m else None


def get_version(pkg):
    return first(r"\bversionName=(\S+)", sh("dumpsys package " + pkg))


pid = sh("pidof tv.danmaku.bili")
if not pid.isnumeric():
    raise SystemExit("B 站主进程未运行。")
result = {
    "time": sh("date '+%F %T %z'"),
    "model": sh("getprop ro.product.model"),
    "firmware": sh("getprop ro.build.PDA"),
    "bilibili": get_version("tv.danmaku.bili"),
    "module": get_version("io.github.fallmoonxd.bilihdr10"),
}
display = sh("dumpsys display")
sf = sh("dumpsys SurfaceFlinger")
rm = sh("dumpsys media.resource_manager")
result["orientation"] = first(r"mCurrentOrientation=(\d+)", display)
result["display_hdr"] = first(r"mIsHdrLayerPresent=(true|false)", display)
result["hbm"] = first(r"mHbmMode=([a-z]+)", display)
result["codecs_present"] = re.findall(
    r"(?m)^\s*Name: (c2\.[\w.]+decoder[\w.]*|OMX\.[\w.]+decoder[\w.]*)\s*$", rm
)[:5]
result["layers"] = []
names = sh("dumpsys SurfaceFlinger --list")
for l in sf.splitlines():
    if "layer: " not in l or "SurfaceView[tv.danmaku.bili/" not in l:
        continue
    match = re.search(r"name: (.+?)@(\d+)#.*?format:\s+(\S+) dataspace:(\S+)", l)
    if not match:
        continue
    prefix = match[1] + "@" + match[2]
    frame = {"format": match[3], "dataspace": match[4]}
    layer = first(
        r"RequestedLayerState\{(" + re.escape(prefix) + r"\(BLAST\)#\d+)", names
    )
    if layer:
        sample = sh("dumpsys SurfaceFlinger --latency " + shlex.quote(layer))
        values = [
            int(line.split()[1])
            for line in sample.splitlines()
            if re.fullmatch(r"\d+\s+\d+\s+\d+", line)
        ]
        times = [v for v in values if 0 < v < 2**62]
        if len(times) > 5 and times[-1] > times[0]:
            diff = [(a - b) / 1e6 for a, b in zip(times[1:], times) if a > b]
            frame.update(
                samples=len(times),
                fps=round((len(times) - 1) * 1e9 / (times[-1] - times[0]), 2),
                median_ms=round(statistics.median(diff), 3),
                max_ms=round(max(diff), 3),
            )
    result["layers"].append(frame)
log = sh("logcat -d --pid=" + pid + " -v brief -s BiliPQ:V")
result["recent_process_log_not_current_frame"] = [
    m[1]
    for m in re.finditer(r"(?m)^[IVD]/BiliPQ\s*\(\s*\d+\): (.*)$", log)
    if re.match(
        r"(?:installed render adapter|video dv|HLG -> PQ|window RGB bits|ST2086|input pass bits|rebuild |selected RGB10|switching video)",
        m[1],
    )
][-11:]
result["hdr10_surface"] = any(
    x["dataspace"].lower() in ("0x09c60000", "0x9c60000") and "1010102" in x["format"]
    for x in result["layers"]
)
result["sdr_surface"] = any(
    x["dataspace"].lower() in ("0x08810000", "0x8810000") and "8888" in x["format"]
    for x in result["layers"]
)
text = json.dumps(result, indent=2, ensure_ascii=False)
print(text)
if args.output:
    args.output.write_text(text + "\n", encoding="utf8")
if args.expect == "hdr" and not (
    result["display_hdr"] == "true" and result["hdr10_surface"]
):
    raise SystemExit(2)
if args.expect == "sdr" and not (
    result["display_hdr"] == "false"
    and result["sdr_surface"]
    and not result["hdr10_surface"]
):
    raise SystemExit(2)
