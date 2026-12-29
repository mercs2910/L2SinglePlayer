"""Checks for the five workers' class quests. Run with python3 -B kb/tools/test_artisan_quests.py."""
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
SECOND_CLASS = {
    55: (54, (216, 221, 225)),
    57: (56, (216, 221, 231)),
    17: (15, (215, 217, 227)),
    43: (42, (215, 219, 227)),
    34: (32, (211, 219, 222)),
}
TRIALS = sorted({qid for _, trials in SECOND_CLASS.values() for qid in trials})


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
            (215, 10, 2729, 1, [27117], 30036),
            (215, 13, 2732, 1, [27118], 30652),
            (217, 2, 2746, 1, [20036, 20044, 27120], 30154),
            (217, 2, 2747, 1, [20013, 20019, 27121], 30154),
        ]:
            with self.subTest(quest=qid, item=item):
                hunt, back = QUESTS[qid]["steps"][cond - 1:cond + 1]
                self.assertEqual((hunt["cond"], hunt["do"]), (cond, "hunt"))
                self.assertTrue(hunt["spots"])
                need = next(row for row in hunt["items"] if row["id"] == item)
                self.assertEqual((need["count"], need["mobs"]), (count, mobs))
                self.assertEqual((back["do"], back["npc"]), ("talk", npc))

    def test_all_five_second_class_marks(self):
        for target, (source, trials) in SECOND_CLASS.items():
            with self.subTest(target=target):
                change = CHANGES[target]
                self.assertEqual((change["from"], change["level"]), (source, 40))
                self.assertTrue(change["complete"] and change["masters"])
                self.assertEqual(len(change["items"]), 3)
                for qid, mark, level in zip(trials, change["items"], (35, 37, 39)):
                    plan = QUESTS[qid]
                    self.assertEqual(change["quests"][str(mark)], [qid])
                    self.assertIn(mark, plan["gives_marks"])
                    self.assertEqual(plan["min"], level)
                    self.assertIn(source, plan["classes"])
                    self.assertIn("prof2", plan["kind"])
        for qid in TRIALS:
            steps = QUESTS[qid]["steps"]
            for cond, step in enumerate(steps, 1):
                with self.subTest(quest=qid, cond=cond):
                    self.assertEqual(step["cond"], cond)
                    self.assertIn(step["do"], ("talk", "kill", "hunt", "meet"))
                    if step["do"] == "talk":
                        self.assertTrue(step["npc"] and len(step["xyz"]) == 3)
                    else:
                        self.assertTrue(step["spots"])

    def test_second_class_dialog_and_key_materials(self):
        for qid, cond, npc in [(211, 7, 30646), (211, 10, 30646), (215, 2, 30649), (215, 7, 30651),
                               (219, 10, 30613), (221, 1, 30531), (225, 17, 30628), (227, 7, 30732), (231, 1, 30533)]:
            with self.subTest(quest=qid, cond=cond):
                step = QUESTS[qid]["steps"][cond - 1]
                self.assertEqual((step["do"], step["npc"]), ("meet" if qid == 211 else "talk", npc))
        self.assertTrue({"30646-04.htm", "30646-06.htm"} <= set(QUESTS[211]["events"]))
        self.assertTrue({"30103-06c.htm", "30103-07c.htm", "30103-09a.htm", "30103-09b.htm"} <= set(QUESTS[216]["events"]))
        self.assertEqual({it["id"]: it["count"] for it in QUESTS[221]["steps"][6]["items"]},
                         {3273: 20, 3274: 10, 3275: 10})

    def test_reformer_battles(self):
        steps = QUESTS[227]["steps"]
        diary, = steps[0]["items"]
        self.assertEqual((diary["id"], diary["count"], diary["mobs"]), (2831, 7, [27099]))
        for cond, mob in [(2, 27128), (6, 27129), (8, 27130), (12, 27131), (15, 27132)]:
            step = steps[cond - 1]
            self.assertEqual((step["do"], step["mobs"]), ("kill", [mob]))
            self.assertTrue(step["quest_spawned"])

    @unittest.skipUnless((DATA / "scripts").is_dir(), "Requires an installed Interlude datapack")
    def test_regenerate_from_game_scripts(self):
        # Read only the affected scripts. No server process or generated files needed.
        qids = TRIALS + [413, 417, 418]
        targets = [42, 54, 56, *SECOND_CLASS]
        source = BytesIO()
        with ZipFile(source, "w") as archive:
            for name in ("Recipes.xml", "scripts/ai/areas/DwarvenVillage/Toma/Toma.java"):
                archive.write(DATA / name, name)
            for qid in qids:
                script = QUESTS[qid]["script"]
                name = f"scripts/quests/{script}/{script}.java"
                archive.write(DATA / name, name)
            for script in sorted({CHANGES[target]["script"] for target in targets}):
                name = f"scripts/village_master/{script}/{script}.java"
                archive.write(DATA / name, name)
        builder = Builder(KB, source)
        self.addCleanup(builder.zip.close)
        builder.journal = {qid: builder.journal[qid] for qid in qids}
        quests, changes = builder.build()
        self.assertEqual(quests, [QUESTS[i] for i in qids])
        by_target = {c["to"]: c for c in changes}
        for target in targets:
            self.assertEqual(by_target[target], CHANGES[target])


if __name__ == "__main__":
    unittest.main()
