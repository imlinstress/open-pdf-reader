#!/usr/bin/env python3
"""Merge the aapt2 base APK with dex files, native libraries and license assets."""
import os
import sys
import zipfile

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
build = os.path.join(root, "build")
base = os.path.join(build, "base.apk")
out = os.path.join(build, "unsigned.apk")
aar = os.path.join(root, "deps", "pdfium-android-1.9.0.aar")
pdfbox_aar = os.path.join(root, "deps", "pdfbox-android-2.0.27.0.aar")
abis = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

with zipfile.ZipFile(base, "r") as zin, zipfile.ZipFile(out, "w") as zout:
    for item in zin.infolist():
        zout.writestr(item, zin.read(item.filename))

    for name in sorted(os.listdir(os.path.join(build, "apk"))):
        if name.startswith("classes") and name.endswith(".dex"):
            with open(os.path.join(build, "apk", name), "rb") as f:
                zout.writestr(name, f.read(), compress_type=zipfile.ZIP_DEFLATED)

    with zipfile.ZipFile(aar, "r") as zdep:
        for item in zdep.infolist():
            if not item.filename.startswith("jni/"):
                continue
            parts = item.filename.split("/")
            if len(parts) != 3 or parts[1] not in abis:
                continue
            dest = "lib/" + parts[1] + "/" + parts[2]
            zout.writestr(dest, zdep.read(item.filename), compress_type=zipfile.ZIP_STORED)

    # PDFBox-Android needs its cmap/glyphlist/afm resources as APK assets.
    with zipfile.ZipFile(pdfbox_aar, "r") as zdep:
        for item in zdep.infolist():
            if not item.filename.startswith("assets/") or item.is_dir():
                continue
            zout.writestr(item.filename, zdep.read(item.filename),
                          compress_type=zipfile.ZIP_DEFLATED)

    assets_dir = os.path.join(root, "app", "assets")
    for dirpath, _, filenames in os.walk(assets_dir):
        for fn in sorted(filenames):
            full = os.path.join(dirpath, fn)
            rel = os.path.relpath(full, os.path.join(root, "app"))
            zout.writestr(rel, open(full, "rb").read(), compress_type=zipfile.ZIP_DEFLATED)

print("Wrote", out)
