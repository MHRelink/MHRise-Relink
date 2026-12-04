"""Compile real Android callers after excluding every optional module, in a D-drive copy."""
from __future__ import annotations

import argparse
import concurrent.futures
import json
import pathlib
import re
import shlex
import shutil
import subprocess
import sys


SOURCES = (
    "nnsdk/nvn/program.cpp",
    "nnsdk/nvn/game_tweaks.cpp",
    "nnsdk/nvn/vk.cpp",
    "nnsdk/nvn/hud.cpp",
    "nnsdk/nvn/window.cpp",
    "nnsdk/nvn/lsfg/framegen.cpp",
    "nnsdk/nvn/executor.cpp",
    "nnsdk/hid.cpp",
    "nnsdk/hid_vibration.cpp",
    "loader/android_main.cpp",
    "loader/rise_touch.cpp",
    "loader/rise_hud_layout.cpp",
)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=pathlib.Path, default=pathlib.Path(__file__).resolve().parents[2])
    parser.add_argument("--build", type=pathlib.Path)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--jobs", type=int, default=2)
    args = parser.parse_args()
    root = args.root.resolve()
    build = (args.build or root / "build/android-release").resolve()
    output = args.out.resolve()
    # The user's global policy reserves D: for assistant-created outputs and temporary build files.
    if output.drive.lower() != "d:":
        parser.error("--out must be on D:")
    original = root / "runtime/src"
    if output == root or output.is_relative_to(original) or original.is_relative_to(output):
        parser.error("--out must be outside runtime/src and must not contain the workspace")
    output.mkdir(parents=True, exist_ok=True)
    mirror = output / "runtime-src"
    shutil.copytree(original, mirror, dirs_exist_ok=True)
    ninja = shutil.which("ninja")
    if not ninja:
        parser.error("ninja is required")
    build_text = (build / "build.ninja").read_text(encoding="utf-8")
    targets = {}
    for source in SOURCES:
        escaped = (original / source).as_posix().replace(":", "$:")
        match = re.search(r"^build (.*?): \S+ " + re.escape(escaped) + r"(?: \||$)", build_text, re.M)
        if not match:
            parser.error(f"No compile target found for {source}")
        targets[source] = match.group(1)

    def normalize(value: str) -> str:
        return str(pathlib.Path(value).resolve()).replace("\\", "/").rstrip("/").lower()

    module_path = normalize(str(root / "modules"))

    def compile_source(source: str) -> dict:
        raw = subprocess.check_output([ninja, "-C", str(build), "-t", "commands", targets[source]], text=True)
        command = shlex.split(raw.strip().splitlines()[-1].replace("\\", "/"))
        filtered = []
        index = 0
        while index < len(command):
            word = command[index]
            if word in ("-o", "-MF", "-MT", "-MQ"):
                index += 2
                continue
            if word in ("-MD", "-MMD", "-c", "-g") or re.fullmatch(r"-O[0-9sgz]", word):
                index += 1
                continue
            if word in ("-I", "-isystem") and index + 1 < len(command):
                path = command[index + 1]
                if normalize(path) == module_path:
                    index += 2
                    continue
            if word.startswith("-I") and normalize(word[2:]) == module_path:
                index += 1
                continue
            if word == (original / source).as_posix():
                index += 1
                continue
            word = word.replace(original.as_posix(), mirror.as_posix())
            filtered.append(word)
            index += 1
        object_file = output / (source.replace("/", "_") + ".o")
        filtered += ["-O0", "-g0", "-c", str(mirror / source), "-o", str(object_file)]
        if any(module_path in normalize(word[2:]) for word in filtered if word.startswith("-I")):
            raise RuntimeError("Optional-module include directory remained in command")
        result = subprocess.run(filtered, cwd=build, text=True, capture_output=True)
        log_file = output / (source.replace("/", "_") + ".log")
        log_file.write_text(result.stdout + result.stderr, encoding="utf-8")
        return {"source": source, "exit_code": result.returncode, "object": str(object_file), "log": str(log_file)}

    with concurrent.futures.ThreadPoolExecutor(max_workers=max(1, args.jobs)) as pool:
        results = list(pool.map(compile_source, SOURCES))
    (output / "results.json").write_text(json.dumps(results, indent=2), encoding="utf-8")
    for result in results:
        print(("PASS " if result["exit_code"] == 0 else "FAIL ") + result["source"])
        if result["exit_code"]:
            print(pathlib.Path(result["log"]).read_text(encoding="utf-8")[-5000:])
    return int(any(result["exit_code"] for result in results))


if __name__ == "__main__":
    sys.exit(main())
