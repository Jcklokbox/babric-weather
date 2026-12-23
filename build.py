#!/usr/bin/env python3
"""Build Babric Weather against the exact Java Beta b1.7.3 Babric client."""
# Cache, checksum, packaging and Knot bootstrap adapted from Resonate.
# Copyright (c) 2026 Resonate contributors. See tools/LICENSE-Resonate.txt.
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import zipfile


ROOT = Path(__file__).resolve().parent
SCRATCH = ROOT / ".repro"
DIST = ROOT / "build" / "dist"
TOOLS = ROOT / "tools"
MAIN = ROOT / "src" / "main"
TEST = ROOT / "src" / "test"
PINS = json.loads((TOOLS / "dependencies.json").read_text(encoding="utf-8"))
DATE = (1980, 1, 1, 0, 0, 0)
GAME = "b1.7.3"
BOOT_CLASS = "weather.build.Bootstrap"
KNOT_CLASS = "net.fabricmc.loader.impl.launch.knot.KnotClient"


def log(message):
    print(message, flush=True)


def digest(path, algorithm="sha256"):
    h = hashlib.new(algorithm)
    with path.open("rb") as stream:
        while True:
            chunk = stream.read(1024 * 1024)
            if not chunk:
                return h.hexdigest()
            h.update(chunk)


def matches(path, pin):
    return path.is_file() and all(
        digest(path, field) == pin[field] for field in ("sha256", "sha1") if field in pin
    )


def fetch(name, pin, offline):
    """Populate only a digest-verified cache; never pass a mismatched jar to Java."""
    target = SCRATCH / "deps" / name
    if matches(target, pin):
        return target
    if offline:
        raise RuntimeError(f"No verified local copy of {name}; rerun without --offline.")
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(prefix=".download-", dir=target.parent, delete=False) as tmp:
        temp = Path(tmp.name)
    try:
        log(f"Fetching {name}")
        subprocess.run(
            ["curl", "--fail", "--location", "--silent", "--show-error",
             "--proto", "=https", "--proto-redir", "=https", "--connect-timeout", "18",
             "--retry", "1", "--max-time", "75", "--output", str(temp), pin["url"]],
            check=True, timeout=165,
        )
        if not matches(temp, pin):
            raise RuntimeError(f"Hash mismatch for {name}; refusing to use it.")
        temp.replace(target)
    finally:
        temp.unlink(missing_ok=True)
    return target


def fetch_group(group, offline):
    return {name: fetch(name, pin, offline) for name, pin in PINS[group].items()}


def command(program):
    java_home = os.environ.get("JAVA_HOME")
    path = Path(java_home, "bin", program) if java_home else shutil.which(program)
    if not path or not Path(path).is_file():
        raise RuntimeError(f"Java 17 JDK required ({program} not found). Set JAVA_HOME or PATH.")
    return str(Path(path).resolve())


def java_env(**overrides):
    omitted = {"JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "CLASSPATH"}
    return {key: value for key, value in os.environ.items() if key not in omitted} | overrides


def check_jdk(java, javac):
    for program, pattern in ((javac, r"^javac 17(?:\D|$)"), (java, r'^(?:openjdk|java) version "17(?:\D|$)')):
        version = subprocess.run([program, "-version"], env=java_env(), check=True,
                                 text=True, capture_output=True, timeout=20)
        found = (version.stdout + version.stderr).strip().splitlines()[0]
        if not re.match(pattern, found):
            raise RuntimeError(f"Expected Java 17 for reproducible compilation and tests, got {found!r}.")


def classpath(jars):
    return os.pathsep.join(map(str, jars))


def compile_java(javac, out, files, cp):
    out.mkdir(parents=True)
    subprocess.run(
        [javac, "-J-XX:ActiveProcessorCount=2", "--release", "17", "-proc:none",
         "-implicit:none", "-encoding", "UTF-8", "-classpath", classpath(cp), "-d", str(out),
         *map(str, sorted(files))],
        env=java_env(), check=True, timeout=180, cwd=ROOT,
    )


def under(directory, glob="*"):
    return {p.relative_to(directory).as_posix(): p for p in directory.rglob(glob) if p.is_file()}


def jar(path, *groups):
    manifest = "META-INF/MANIFEST.MF"
    entries = {manifest: b"Manifest-Version: 1.0\r\n\r\n"}
    for group in groups:
        for name, data in group.items():
            if name in entries:
                raise RuntimeError(f"Duplicate JAR entry: {name}")
            entries[name] = data
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(prefix=".jar-", dir=path.parent, delete=False) as tmp:
        temp = Path(tmp.name)
    try:
        with zipfile.ZipFile(temp, "w", compression=zipfile.ZIP_STORED) as out:
            for name in (manifest, *sorted(n for n in entries if n != manifest)):
                info = zipfile.ZipInfo(name, DATE)
                info.create_system = 3
                info.external_attr = (stat.S_IFREG | 0o644) << 16
                item = entries[name]
                out.writestr(info, item.read_bytes() if isinstance(item, Path) else item)
        temp.chmod(0o644)
        temp.replace(path)
    finally:
        temp.unlink(missing_ok=True)


def bootstrap(java, run, jars):
    launched = subprocess.run(
        [java, "-XX:ActiveProcessorCount=2", "-Xmx512m", "-Djava.awt.headless=true",
         f"-Duser.home={run}", "-Dfabric.gameVersion=" + GAME, "-Dfabric.log.disableAnsi=true",
         "-cp", classpath(jars), KNOT_CLASS, "--gameDir", str(run), "--username", "Build",
         "--assetsDir", str(run / "resources")],
        cwd=run, env=java_env(), check=True, timeout=180, capture_output=True, text=True,
    )
    if "WEATHER_REMAP_READY" not in launched.stdout.splitlines():
        raise RuntimeError("The Babric remapping bootstrap did not run.")


def remap(java, javac, client, core, work):
    # The cache key changes with the client, the remapper/namespace inputs, or the bootstrap.
    key = hashlib.sha256((TOOLS / "Bootstrap.java").read_bytes())
    for name in sorted(core):
        key.update(PINS["core"][name]["sha256"].encode("ascii"))
    key.update(digest(client).encode("ascii"))
    saved = SCRATCH / "remapped" / (key.hexdigest() + ".jar")
    checksum = saved.with_suffix(".sha256")
    if checksum.is_file() and saved.is_file() and digest(saved) == checksum.read_text().strip():
        return saved
    log("Remapping the official Beta client with Babric Knot (headless)")
    boot = work / "boot-classes"
    compile_java(javac, boot, [TOOLS / "Bootstrap.java"], [core["bload.jar"]])
    run = work / "bootstrap"
    mods = run / "mods"
    mods.mkdir(parents=True)
    mod = dict(schemaVersion=1, id="weather_build_bootstrap", version="1.0",
               environment="client", entrypoints={"preLaunch": [BOOT_CLASS]})
    jar(mods / "bootstrap.jar", under(boot), {"fabric.mod.json": json.dumps(mod).encode("utf-8")})
    bootstrap(java, run, [*core.values(), client])
    produced = list((run / ".fabric" / "remappedJars").glob("*/client-intermediary.jar"))
    if len(produced) != 1:
        raise RuntimeError("Expected exactly one Knot-generated client-intermediary.jar.")
    with zipfile.ZipFile(produced[0]) as check:
        if "net/minecraft/class_18.class" not in check.namelist():
            raise RuntimeError("Knot output is not in the expected intermediary namespace.")
    saved.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(prefix=".remapped-", dir=saved.parent, delete=False) as tmp:
        temp = Path(tmp.name)
    try:
        shutil.copyfile(produced[0], temp)
        temp.replace(saved)
    finally:
        temp.unlink(missing_ok=True)
    checksum.write_text(digest(saved) + "\n", encoding="ascii")
    return saved


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--client", type=Path, help="Local exact official Java Beta b1.7.3 client JAR")
    parser.add_argument("--test", action="store_true", help="Check field and integration contracts")
    parser.add_argument("--offline", action="store_true", help="Use verified files already in .repro/deps")
    opts = parser.parse_args()
    java, javac = command("java"), command("javac")
    check_jdk(java, javac)
    client = opts.client.resolve() if opts.client else fetch("client.jar", PINS["client"], opts.offline)
    if not matches(client, PINS["client"]):
        raise RuntimeError("--client must point to the unmodified official b1.7.3 client JAR (SHA-1 43db9b498cb67058d2e12d394e6507722e71bb45).")
    core = fetch_group("core", opts.offline)
    optional = fetch_group("compileOnly", opts.offline)
    version = json.loads((MAIN / "resources" / "fabric.mod.json").read_text(encoding="utf-8"))["version"]
    if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9.+-]*", version):
        raise RuntimeError("fabric.mod.json must declare a concrete, valid release version.")
    product = DIST / f"babric-weather-{version}.jar"
    with tempfile.TemporaryDirectory(prefix="work-", dir=SCRATCH) as scratch:
        work = Path(scratch)
        mapped = remap(java, javac, client, core, work)
        compile_cp = [mapped, core["lwjgl.jar"], core["bload.jar"], core["b-sponge-mixin.jar"], *optional.values()]
        compiled = work / "main-classes"
        compile_java(javac, compiled, (MAIN / "java").rglob("*.java"), compile_cp)
        jar(product, under(compiled), under(MAIN / "resources"))
        log(f"{product.relative_to(ROOT)}  SHA-256 {digest(product)}")
        if opts.test:
            classes = work / "test-classes"
            compile_java(javac, classes, (TEST / "java").rglob("*.java"), [product, *compile_cp])
            subprocess.run(
                [java, "-cp", classpath([classes, product, *compile_cp]), "io.github.jcklokbox.weather.FieldTest"],
                cwd=work, env=java_env(), check=True, timeout=90,
            )


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError, subprocess.SubprocessError, zipfile.BadZipFile) as exc:
        sys.exit(f"Build failed: {exc}")
