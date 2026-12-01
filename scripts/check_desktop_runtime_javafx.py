#!/usr/bin/env python3
"""Fail when a packaged desktop runtime carries its own JavaFX.

Kelma Review ships JavaFX as the org.openjfx jars on its class path (one
version, natives extracted from those jars). A JDK that bundles JavaFX (for
example a Zulu "fx" build picked as Gradle's daemon toolchain) makes jlink copy
its JavaFX modules and natives into the runtime too. The two versions then mix
at run time and the WebKit card renderer crashes on start: every Windows build
from 1.0.19 to 1.0.28 crashed this way (0xC0000005 right after jfxwebkit.dll).

Usage: check_desktop_runtime_javafx.py <app image directory>
"""

from __future__ import annotations

import sys
from pathlib import Path

NATIVE_NAMES = ("jfxwebkit", "glass", "prism_d3d", "prism_es2", "javafx_font")


def problems(root: Path) -> list[str]:
    found: list[str] = []
    runtimes = [path.parent for path in root.rglob("release") if "runtime" in path.parts and path.is_file()]
    if not runtimes:
        return [f"no packaged runtime under {root}"]
    for runtime in runtimes:
        release = (runtime / "release").read_text(encoding="utf-8", errors="replace")
        modules = next((line for line in release.splitlines() if line.startswith("MODULES=")), "")
        javafx_modules = sorted({word.strip('"') for word in modules.split() if word.strip('"').startswith("javafx.")})
        if javafx_modules:
            found.append(f"{runtime}: the runtime includes JavaFX modules {', '.join(javafx_modules)}")
        for path in runtime.rglob("*"):
            if path.is_file() and path.stem.lower().lstrip("lib") in NATIVE_NAMES:
                found.append(f"{path}: a JavaFX native library inside the runtime")
            if path.is_dir() and path.name == "javafx":
                found.append(f"{path}: a JavaFX folder inside the runtime")
    return found


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__.strip().splitlines()[-1], file=sys.stderr)
        return 2
    found = problems(Path(sys.argv[1]))
    for problem in found:
        print(problem, file=sys.stderr)
    if found:
        print("The packaged runtime must not carry JavaFX: build with a JDK without JavaFX "
              "(gradle/gradle-daemon-jvm.properties).", file=sys.stderr)
        return 1
    print("Packaged runtime carries no JavaFX of its own.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
