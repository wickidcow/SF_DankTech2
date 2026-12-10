"""Shared disposable Paper flat-world settings and closed-console gate."""
import json
from pathlib import Path


FLAT_WORLD_SETTINGS = json.dumps({
    "biome": "minecraft:plains",
    "layers": [
        {"block": "minecraft:bedrock", "height": 1},
        {"block": "minecraft:dirt", "height": 2},
        {"block": "minecraft:grass_block", "height": 1},
    ],
    "features": False,
    "lakes": False,
    "structure_overrides": [],
}, separators=(",", ":"))


def flat_world_properties() -> str:
    return ("level-type=minecraft:flat\n"
            f"generator-settings={FLAT_WORLD_SETTINGS}\n"
            "generate-structures=false\n")


def require_clean_world_log(log: Path) -> None:
    """Reject known generator/ownership errors after the fixture JVM exits.

    Other errors, including deliberately injected registry refusal, are not
    classified here; the corresponding phase must still prove its own gates.
    """
    if not log.is_file():
        raise RuntimeError(f"Missing or empty fixture console: {log}")
    seen = False
    with log.open(encoding="utf-8", errors="replace") as console:
        for line in console:
            seen |= bool(line.strip())
            lowered = line.lower()
            if "no key layers in maplike" in lowered:
                raise RuntimeError(f"Flat-world settings rejected: {log}: {line.strip()}")
            if "thread failed main thread check" in lowered or "accessing poi chunk" in lowered:
                raise RuntimeError(f"Fixture ownership violation: {log}: {line.strip()}")
    if not seen:
        raise RuntimeError(f"Missing or empty fixture console: {log}")
