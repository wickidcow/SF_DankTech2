import json
from pathlib import Path
import tempfile
import unittest

from scripts.runtime.fixture_world import flat_world_properties, require_clean_world_log


class FixtureWorldTest(unittest.TestCase):
    def test_classic_flat_settings_are_explicit(self):
        properties = dict(line.split("=", 1) for line in flat_world_properties().splitlines())
        self.assertEqual(properties["level-type"], "minecraft:flat")
        self.assertEqual(properties["generate-structures"], "false")
        settings = json.loads(properties["generator-settings"])
        self.assertEqual(settings["biome"], "minecraft:plains")
        self.assertEqual(settings["layers"], [
            {"block": "minecraft:bedrock", "height": 1},
            {"block": "minecraft:dirt", "height": 2},
            {"block": "minecraft:grass_block", "height": 1},
        ])
        self.assertIs(settings["features"], False)
        self.assertIs(settings["lakes"], False)
        self.assertEqual(settings["structure_overrides"], [])

    def test_known_errors_refuse_even_with_pass_marker(self):
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / "console.log"
            for marker in ("No key layers in MapLike[{}]", "Thread failed main thread check", "Accessing poi chunk"):
                for body in (f"{marker}\nPASS\n", f"PASS\n{marker}\n"):
                    with self.subTest(body=body):
                        log.write_text(body, encoding="utf-8")
                        with self.assertRaises(RuntimeError):
                            require_clean_world_log(log)

    def test_missing_empty_and_whitespace_only_logs_refuse(self):
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / "console.log"
            with self.assertRaisesRegex(RuntimeError, "Missing or empty"):
                require_clean_world_log(log)
            for body in ("", " \n\t\n"):
                log.write_text(body, encoding="utf-8")
                with self.assertRaisesRegex(RuntimeError, "Missing or empty"):
                    require_clean_world_log(log)

    def test_clean_and_expected_registry_refusal_logs_remain_admissible(self):
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / "console.log"
            for body in ("Done\nPASS\nStopping server\n",
                         "ERROR: Pending Dank migration evidence prevents registry startup.\nPASS\n"):
                with self.subTest(body=body):
                    log.write_text(body, encoding="utf-8")
                    require_clean_world_log(log)


if __name__ == "__main__":
    unittest.main()
