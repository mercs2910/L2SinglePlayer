"""Regression checks for the five workers' first class quests. Run with python3 -B kb/tools/test_artisan_quests.py."""
from io import BytesIO
import json
from pathlib import Path
import unittest
from zipfile import ZipFile

from kb_quest_plan import Builder


KB = Path(__file__).resolve().parents[1]
DATA = KB.parent / "server/game/data"
PLAN = json.loads((KB / "quest_plan.json").read_text(encoding="utf-8"))
QUESTS = {q["id"]: q for q in PLAN["quests"]}
CHANGES = {c["to"]: c for c in PLAN["professions"]}


class ArtisanQuests(unittest.TestCase):
    def test_all_five_can_earn_their_first_class(self):
        for target, quest, mark in [(54, 417, 1642), (56, 418, 1635), (15, 405, 1201), (42, 413, 1270), (32, 410, 1244)]:
            with self.subTest(target=target):
                change, plan = CHANGES[target], QUESTS[quest]
                self.assertTrue(change["complete"] and change["masters"])
                self.assertEqual(change["quests"], {str(mark): [quest]})
                self.assertEqual((plan["min"], change["level"]), (19, 20))
                self.assertIn(change["from"], plan["classes"])
                self.assertIn("prof1", plan["kind"])
                self.assertIn(mark, plan["gives_marks"])

    def test_scavenger_deliveries_and_route(self):
        q = QUESTS[417]
        self.assertEqual(q["start"]["npc"], 30524)
        self.assertTrue({30525, 30517, 30538} <= {row[0] for row in q["npcs"]})
        self.assertTrue({"30519_1", "30519_2", "30556-06b.htm", "31958-02.htm"} <= set(q["events"]))
        steps = {s["cond"]: s for s in q["steps"]}
        self.assertEqual(list(steps), list(range(1, 13)))
        for cond, npc in [(1, 30519), (2, 30519), (3, 30519), (4, 30556), (6, 30556), (8, 30556),
                          (9, 30316), (10, 30557), (11, 30316), (12, 31958)]:
            s = steps[cond]
            self.assertEqual((s["do"], s["npc"]), ("talk", npc))
            self.assertEqual("xyz" in s, npc != 30556)
        self.assertEqual(steps[5]["spawned_by"], [20777])

    def test_hunts_and_returns(self):
        for qid, cond, item, count, mobs, npc in [
            (413, 2, 1264, 5, [20776], 30377),
            (413, 5, 1268, 10, [20457, 20458, 20514, 20515], 30375),
            (417, 5, 1655, 5, [20777, 27058], 30556),
            (417, 7, 1656, 20, [20403, 20508], 30556),
            (418, 1, 1636, 10, [20389], 30527),
            (418, 1, 1637, 2, [20390], 30527),
        ]:
            with self.subTest(quest=qid, item=item):
                hunt, back = QUESTS[qid]["steps"][cond - 1:cond + 1]
                self.assertEqual((hunt["cond"], hunt["do"]), (cond, "hunt"))
                self.assertTrue(hunt["spots"])
                need = next(row for row in hunt["items"] if row["id"] == item)
                self.assertEqual((need["count"], need["mobs"]), (count, mobs))
                self.assertEqual((back["do"], back["npc"]), ("talk", npc))

    @unittest.skipUnless((DATA / "scripts").is_dir(), "Requires an installed Interlude datapack")
    def test_regenerate_from_game_scripts(self):
        # Read only the affected scripts. No server process or generated files needed.
        source = BytesIO()
        with ZipFile(source, "w") as archive:
            for qid in (413, 417, 418):
                script = QUESTS[qid]["script"]
                name = f"scripts/quests/{script}/{script}.java"
                archive.write(DATA / name, name)
            for target in (42, 54, 56):
                script = CHANGES[target]["script"]
                name = f"scripts/village_master/{script}/{script}.java"
                archive.write(DATA / name, name)
        builder = Builder(KB, source)
        self.addCleanup(builder.zip.close)
        builder.journal = {qid: builder.journal[qid] for qid in (413, 417, 418)}
        quests, changes = builder.build()
        self.assertEqual(quests, [QUESTS[i] for i in (413, 417, 418)])
        by_target = {c["to"]: c for c in changes}
        for target in (42, 54, 56):
            self.assertEqual(by_target[target], CHANGES[target])


if __name__ == "__main__":
    unittest.main()
