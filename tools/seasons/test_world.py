import json
from pathlib import Path
import tempfile
import unittest

import world


class Seasons(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.game = Path(temp.name)
        self.cfg = self.game / "config/GeoEngine.ini"
        self.cfg.parent.mkdir()
        self.old = b"# Keep this\r\nGeoDataPath = ./data/geodata/\r\nPathFinding = 2\r\n"
        self.cfg.write_bytes(self.old)
        self.profile = self.game / "lineage-v.json"
        self.ice = self.game / "data/icegeo"
        self.ice.mkdir(parents=True)
        geo = self.game / "data/geodata"
        geo.mkdir()
        (geo / "23_24.l2j").write_bytes(b"original")
        (self.ice / "23_24.l2j").write_bytes(b"winter")
        (self.ice / "ice.bin").write_bytes(bytes([0, 0, 1, 0, 2, 0]))
        (self.ice / "manifest.json").write_text(json.dumps(world.inventory(self.game / "data", self.ice)))

    def test_weather_is_independent_and_mode_only_changes_on_restart(self):
        self.assertEqual(world.requested(self.profile), "summer")
        self.profile.write_text('{"appearance":{"weather":"blizzard"}}')
        self.assertEqual(world.requested(self.profile), "summer")
        self.profile.write_text('{"appearance":{"weather":"clear","winter":true}}')
        self.assertEqual(world.resolve(self.game), "summer")
        self.assertEqual(world.resolve(self.game, world.requested(self.profile)), "winter")
        self.assertEqual(self.cfg.read_bytes(), self.old.replace(b"geodata", b"icegeo"))
        self.profile.write_text('{"appearance":{"winter":false}}')
        self.assertEqual(world.resolve(self.game), "winter")
        self.assertEqual(world.resolve(self.game, world.requested(self.profile)), "summer")
        self.assertEqual(self.cfg.read_bytes(), self.old)

    def test_bad_preferences_do_not_request_a_change(self):
        for raw in ('{', '[]', '{"appearance":null}', '{"appearance":{"winter":"false"}}'):
            self.profile.write_text(raw)
            self.assertIsNone(world.requested(self.profile))

    def test_no_partial_transition_if_region_is_missing_or_corrupt(self):
        region = self.ice / "23_24.l2j"
        region.write_bytes(b"broken")
        with self.assertRaises(ValueError):
            world.resolve(self.game, "winter")
        region.unlink()
        with self.assertRaises(ValueError):
            world.resolve(self.game, "winter")
        self.assertEqual(self.cfg.read_bytes(), self.old)

    def test_bad_mask_blocks_client_and_allows_return_to_summer(self):
        world.resolve(self.game, "winter")
        (self.ice / "ice.bin").write_bytes(b"x")
        with self.assertRaises(ValueError):
            world.resolve(self.game)
        self.assertEqual(world.resolve(self.game, "summer"), "summer")

    def test_custom_or_duplicate_paths_are_never_rewritten(self):
        for data in (self.old * 2, self.old.replace(b"geodata", b"custom")):
            self.cfg.write_bytes(data)
            with self.assertRaises(ValueError):
                world.resolve(self.game, "winter")
            self.assertEqual(self.cfg.read_bytes(), data)


if __name__ == "__main__":
    unittest.main()
