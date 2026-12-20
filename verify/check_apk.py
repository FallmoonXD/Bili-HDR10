"""Check the module entry and scope of a built APK without installing it."""

import argparse
import hashlib
import re
import zipfile
from pathlib import Path

ENTRY = "io.github.fallmoonxd.bilihdr10.Entry"
SCOPE = "tv.danmaku.bili"


def check(apk):
    expected = {
        "java_init.list": ENTRY,
        "scope.list": SCOPE,
        "module.prop": (
            "minApiVersion=102\n"
            "targetApiVersion=102\n"
            "staticScope=true\n"
            "exceptionMode=protective\n"
            "autoHotReload=false"
        ),
    }
    with zipfile.ZipFile(apk) as package:
        bad = package.testzip()
        if bad:
            raise ValueError(f"Archive integrity check failed for {bad}")
        prefix = "META-INF/xposed/"
        members = [n[len(prefix) :] for n in package.namelist() if n.startswith(prefix)]
        if sorted(members) != sorted(expected):
            raise ValueError(f"Unexpected Xposed metadata entries: {members}")
        for name, value in expected.items():
            raw = package.read(prefix + name)
            if raw != (value + "\n").encode("utf-8"):
                raise ValueError(
                    f"Incorrect {name}. Check its contents and line endings."
                )
        # This is a packaging check. Class loading is tested by LSPosed on the device.
        descriptor = ("L" + ENTRY.replace(".", "/") + ";").encode("ascii")
        dexes = (n for n in package.namelist() if re.fullmatch(r"classes\d*\.dex", n))
        if not any(descriptor in package.read(n) for n in dexes):
            raise ValueError("Module entry descriptor not found in DEX files")
    print(f"Entry: {ENTRY}\nScope: {SCOPE}")
    print(f"SHA-256: {hashlib.sha256(apk.read_bytes()).hexdigest()}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    check(parser.parse_args().apk)
