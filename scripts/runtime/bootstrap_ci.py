#!/usr/bin/env python3
"""Build caches in a new disposable Paper fixture, never a production server."""
import argparse
import shutil
import subprocess
import time
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--paper-jar", required=True, type=Path)
    parser.add_argument("--java-home", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    paper = args.paper_jar.resolve(strict=True)
    java = (args.java_home / "bin/java").resolve(strict=True)
    root = args.output.absolute()
    # Atomic directory creation; never reuse, delete or mutate an existing server.
    root.mkdir(parents=False, exist_ok=False)
    shutil.copy2(paper, root / "server.jar")
    (root / "eula.txt").write_text("eula=true\n")
    (root / "server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\n"
        "level-name=world\nlevel-type=minecraft:flat\ngenerate-structures=false\n"
        "view-distance=2\nsimulation-distance=2\npause-when-empty-seconds=-1\n"
    )
    log = root / "bootstrap.log"
    with log.open("wb") as output:
        proc = subprocess.Popen(
            [str(java), "-Xms256M", "-Xmx1024M", "-Dterminal.jline=false",
             "-Dterminal.ansi=false", "-jar", "server.jar", "--nogui"],
            cwd=root, stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 240
            while "Done (" not in log.read_text(errors="replace"):
                if proc.poll() is not None or time.monotonic() >= deadline:
                    raise RuntimeError("Paper bootstrap failed to reach Done; inspect bootstrap.log")
                time.sleep(1)
            if proc.poll() is not None:
                raise RuntimeError("Paper bootstrap exited before clean shutdown")
            proc.stdin.write(b"stop\n")
            proc.stdin.flush()
            if proc.wait(timeout=60) != 0:
                raise RuntimeError("Paper bootstrap failed clean shutdown")
        finally:
            if proc.poll() is None:
                proc.kill()
                proc.wait()
    for directory in ("libraries", "cache", "versions", "world", "config"):
        if not (root / directory).is_dir():
            raise RuntimeError("Missing required bootstrap directory: " + directory)
    text = log.read_text(errors="replace").lower()
    if "thread failed main thread check" in text or "accessing poi chunk" in text:
        raise RuntimeError("Bootstrap logged an ownership violation")


if __name__ == "__main__":
    main()
