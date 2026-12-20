"""Generate an unprotected 10-bit HLG pattern and compare on-device PQ samples."""

import argparse
import json
import math
import pathlib
import struct
import subprocess

# One 8x4 grid. Values are nonlinear R'G'B' before limited-range BT.2020 encoding.
gray = [
    0,
    0.03,
    0.06,
    0.1,
    0.18,
    0.25,
    0.40,
    0.50,
    0.60,
    0.68,
    0.75,
    0.8,
    0.88,
    0.94,
    0.98,
    1,
]
rgb = [(n, n, n) for n in gray] + [
    (0.65, 0.12, 0.06),
    (0.12, 0.65, 0.06),
    (0.10, 0.15, 0.68),
    (0.8, 0.65, 0.32),
    (0.2, 0.53, 0.69),
    (0.73, 0.21, 0.60),
    (0.9, 0.42, 0.25),
    (0.38, 0.7, 0.52),
    (1, 0.05, 0.05),
    (0.05, 1, 0.05),
    (0.05, 0.05, 1),
    (0.92, 0.9, 0.10),
    (0.1, 0.9, 0.88),
    (0.92, 0.1, 0.9),
    (0.93, 0.76, 0.61),
    (0.34, 0.48, 0.65),
]
kr, kg, kb = 0.2627, 0.678, 0.0593


def encode(c):
    r, g, b = c
    y = kr * r + kg * g + kb * b
    return (
        round(64 + 876 * y),
        round(512 + 448 * (b - y) / (1 - kb)),
        round(512 + 448 * (r - y) / (1 - kr)),
    )


def rgb_from_codes(p):
    y, cb, cr = (p[0] - 64) / 876, (p[1] - 512) / 896, (p[2] - 512) / 896
    r = y + 2 * (1 - kr) * cr
    b = y + 2 * (1 - kb) * cb
    return [max(0, min(1, e)) for e in (r, (y - kr * r - kb * b) / kg, b)]


def inverse_hlg(e):
    a = 0.17883277
    b = 1 - 4 * a
    c = 0.5 - a * math.log(4 * a)
    return e**2 / 3 if e <= 0.5 else (math.exp((e - c) / a) + b) / 12


def pq_code(nits):
    a = (nits / 10000) ** (2610 / 16384)
    return round(
        1023 * ((3424 / 4096 + 2413 / 128 * a) / (1 + 2392 / 128 * a)) ** (2523 / 32)
    )


def ref(c):
    r, g, b = [inverse_hlg(e) for e in rgb_from_codes(encode(c))]
    scale = 1000 * (kr * r + kg * g + kb * b) ** 0.2
    return [pq_code(x * scale) for x in (r, g, b)]


def make(dst):
    data = bytearray()
    for plane, tile in enumerate([80, 40, 40]):
        for y in range(4):
            row = b"".join(
                struct.pack("<H", encode(rgb[8 * y + x])[plane]) * tile
                for x in range(8)
            )
            data.extend(row * tile)
    subprocess.run(
        [
            "ffmpeg",
            "-v",
            "error",
            "-y",
            "-f",
            "rawvideo",
            "-pix_fmt",
            "yuv420p10le",
            "-s",
            "640x320",
            "-r",
            "30",
            "-i",
            "pipe:0",
            "-c:v",
            "libx265",
            "-preset",
            "ultrafast",
            "-x265-params",
            "lossless=1:keyint=1:log-level=error:pools=2",
            "-color_range",
            "tv",
            "-color_primaries",
            "bt2020",
            "-color_trc",
            "arib-std-b67",
            "-colorspace",
            "bt2020nc",
            "-tag:v",
            "hvc1",
            "-movflags",
            "+faststart",
            str(dst),
        ],
        input=bytes(data) * 4,
        check=True,
    )
    decoded = subprocess.check_output(
        [
            "ffmpeg",
            "-v",
            "error",
            "-i",
            str(dst),
            "-frames:v",
            "1",
            "-f",
            "rawvideo",
            "-pix_fmt",
            "yuv420p10le",
            "pipe:1",
        ]
    )
    assert decoded == data, "encoded source is not lossless"


def compare(file):
    samples = json.loads(file.read_text("utf8"))
    assert len(samples) == 32
    errors = []
    for i, (c, actual) in enumerate(zip(rgb, samples)):
        target = ref(c)
        err = max(abs(x - y) for x, y in zip(target, actual))
        errors.append(err)
        print(i, encode(c), target, actual, "max", err)
    print(
        "10-bit max absolute error: gray=",
        max(errors[:16]),
        "color=",
        max(errors[16:]),
        "overall mean of patch maxima=",
        sum(errors) / len(errors),
    )
    if max(errors) > 4:
        raise SystemExit(3)


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--make", type=pathlib.Path)
    p.add_argument("--compare", type=pathlib.Path)
    a = p.parse_args()
    if a.make:
        make(a.make)
    if a.compare:
        compare(a.compare)
