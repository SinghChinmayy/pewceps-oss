"""Tests for build.py. Run: python3 -m unittest discover -s tool/exercise-seed"""
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build  # noqa: E402


def ex(id_, name, equipment, muscles, source="rdb", **extra):
    base = {"id": id_, "name": name, "aliases": [], "source": source, "equipment": equipment,
            "equipmentDetail": None, "primaryMuscles": muscles, "secondaryMuscles": [], "primaryDetail": [],
            "secondaryDetail": [], "logType": "WEIGHT_REPS", "category": "STRENGTH", "difficulty": None,
            "mechanic": None, "description": "", "instructions": [], "tips": [], "video": None, "images": {},
            "license": None}
    base.update(extra)
    return base


class NameMatching(unittest.TestCase):
    def test_equipment_words_and_plurals_do_not_matter(self):
        self.assertEqual(build.match_key("Cable Tricep Pushdown"), build.match_key("Triceps Pushdown"))

    def test_words_that_change_the_exercise_do_matter(self):
        self.assertNotEqual(build.match_key("Seated Calf Raise"), build.match_key("Standing Calf Raise"))

    def test_order_does_not_matter(self):
        self.assertEqual(build.match_key("Front Cable Raise"), build.match_key("Cable Front Raise"))


class Mapping(unittest.TestCase):
    def test_every_repdb_machine_maps_to_machine(self):
        self.assertEqual(build.rdb_equipment("chest_fly_machine"), "MACHINE")
        self.assertEqual(build.rdb_equipment("hip_abduction_machine"), "MACHINE")

    def test_unknown_values_stop_the_build(self):
        with self.assertRaises(build.MappingError):
            build.map_all(["laser_cannon"], build.RDB_EQUIPMENT, "equipment", "test")

    def test_log_types(self):
        self.assertEqual(build.log_type("Plank", "STRENGTH", [], ["BODYWEIGHT"], True), "DURATION")
        self.assertEqual(build.log_type("Hamstring Stretch", "STRETCHING", [], ["BODYWEIGHT"], True), "DURATION")
        self.assertEqual(build.log_type("Pull-Up", "STRENGTH", ["pull_up_bar"], ["PULL_UP_BAR"], True), "BODYWEIGHT_REPS")
        self.assertEqual(build.log_type("Assisted Pull-Up", "STRENGTH", ["assisted_pullup_machine"], ["MACHINE"], False), "ASSISTED_REPS")
        self.assertEqual(build.log_type("Treadmill Run", "CARDIO", ["treadmill"], ["CARDIO_MACHINE"], False), "DISTANCE_DURATION")
        self.assertEqual(build.log_type("Jump Rope", "CARDIO", ["jump_rope"], ["OTHER"], False), "DURATION")
        self.assertEqual(build.log_type("Bench Press", "STRENGTH", ["barbell"], ["BARBELL"], False), "WEIGHT_REPS")


class Merging(unittest.TestCase):
    def test_same_exercise_is_folded_and_keeps_video_and_alias(self):
        rdb = [ex("rdb:cable-hammer-curl", "Cable Hammer Curl", ["CABLE"], ["BICEPS"])]
        exm = [ex("exm:cable-hammer-curls-rope", "Cable Hammer Curls (Rope Attachment)", ["CABLE"], ["BICEPS"],
                  source="exm", video="https://example.com/v")]
        merged, matches, only = build.merge(rdb, exm, {})
        self.assertEqual(len(merged), 1)
        self.assertEqual(merged[0]["source"], "rdb+exm")
        self.assertEqual(merged[0]["video"], "https://example.com/v")
        self.assertIn("Cable Hammer Curls (Rope Attachment)", merged[0]["aliases"])

    def test_different_equipment_is_not_merged(self):
        rdb = [ex("rdb:crunches", "Crunches", ["BODYWEIGHT"], ["ABS"])]
        exm = [ex("exm:machine-crunch", "Machine Crunch", ["MACHINE"], ["ABS"], source="exm")]
        merged, matches, only = build.merge(rdb, exm, {})
        self.assertEqual(len(merged), 2)
        self.assertEqual(only, ["exm:machine-crunch"])

    def test_identical_name_merges_even_when_equipment_tags_differ(self):
        rdb = [ex("rdb:hack-squat", "Hack Squat", ["MACHINE"], ["QUADS"])]
        exm = [ex("exm:hack-squat", "Hack Squat", ["BARBELL"], ["QUADS"], source="exm")]
        merged, _, only = build.merge(rdb, exm, {})
        self.assertEqual(len(merged), 1)
        self.assertEqual(sorted(merged[0]["equipment"]), ["BARBELL", "MACHINE"])
        self.assertEqual(only, [])

    def test_not_same_list_keeps_two_exercises(self):
        rdb = [ex("rdb:rack-pull", "Rack Pull", ["BARBELL"], ["LOWER_BACK"])]
        exm = [ex("exm:rack-pull-with-bands", "Rack Pull with Bands", ["BARBELL", "BAND"], ["LOWER_BACK"], source="exm")]
        merged, _, _ = build.merge(rdb, exm, {"not_same": [["exm:rack-pull-with-bands", "rdb:rack-pull"]]})
        self.assertEqual(len(merged), 2)


class GeneratedSeed(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.seed, _ = build.build()

    def test_ids_are_unique_and_names_present(self):
        ids = [e["id"] for e in self.seed["exercises"]]
        self.assertEqual(len(ids), len(set(ids)))
        self.assertTrue(all(e["name"] for e in self.seed["exercises"]))

    def test_only_our_enums_appear(self):
        for e in self.seed["exercises"]:
            self.assertTrue(set(e["equipment"]) <= set(build.EQUIPMENT), e["id"])
            self.assertTrue(set(e["primaryMuscles"] + e["secondaryMuscles"]) <= set(build.MUSCLES), e["id"])
            self.assertIn(e["logType"], build.LOG_TYPES, e["id"])

    def test_every_exercise_has_a_main_muscle_and_equipment(self):
        for e in self.seed["exercises"]:
            self.assertTrue(e["equipment"], e["id"])
            self.assertTrue(e["primaryMuscles"] or e["category"] in ("CARDIO", "STRETCHING"), e["id"])

    def test_images_exist_in_the_source(self):
        for e in self.seed["exercises"]:
            for f in e["images"].values():
                self.assertTrue((build.SOURCES / "repdb" / "flat" / f).exists(), f)

    def test_build_is_deterministic(self):
        again, _ = build.build()
        self.assertEqual(again["seedVersion"], self.seed["seedVersion"])

    def test_committed_seed_is_current(self):
        committed = json.loads((build.ASSETS / "seed.json").read_text())
        self.assertEqual(committed["seedVersion"], self.seed["seedVersion"])


if __name__ == "__main__":
    unittest.main()


class GearGuard(unittest.TestCase):
    def test_band_and_plain_versions_are_different_exercises(self):
        self.assertFalse(build.compatible_gear("Deadlift with Bands", "Barbell Deadlift"))

    def test_smith_machine_is_not_a_plain_machine_and_ez_bar_is_not_a_barbell(self):
        self.assertFalse(build.compatible_gear("Machine Bench Press", "Smith Machine Bench Press"))
        self.assertFalse(build.compatible_gear("Close-Grip EZ Bar Curl", "Close-Grip Barbell Curl"))

    def test_names_stating_different_equipment_are_different_exercises(self):
        self.assertFalse(build.compatible_gear("Dumbbell Bench Press", "Barbell Bench Press"))

    def test_a_name_without_equipment_words_is_compatible(self):
        self.assertTrue(build.compatible_gear("Triceps Pushdown", "Cable Tricep Pushdown"))


class NameHints(unittest.TestCase):
    def test_equipment_stated_in_the_name_is_added(self):
        self.assertEqual(build.name_equipment("Reverse Band Bench Press", ["BARBELL"]), ["BARBELL", "BAND"])
        self.assertIn("EZ_BAR", build.name_equipment("Decline EZ Bar Triceps Extension", ["BARBELL"]))
        self.assertIn("MACHINE", build.name_equipment("Smith Incline Shoulder Raise", ["BARBELL"]))

    def test_it_band_is_not_a_resistance_band(self):
        self.assertNotIn("BAND", build.name_equipment("IT Band and Glute Stretch", ["OTHER"]))

    def test_bodyweight_tag_is_dropped_when_the_name_names_equipment(self):
        self.assertEqual(build.name_equipment("Close-Grip Push-Up off of a Dumbbell", ["BODYWEIGHT"]), ["DUMBBELL"])


class MoreLogTypes(unittest.TestCase):
    def test_running_and_walking_have_distance(self):
        self.assertEqual(build.log_type("Walking, Treadmill", "CARDIO", [], ["OTHER"], False), "DISTANCE_DURATION")
        self.assertEqual(build.log_type("Jogging, Treadmill", "CARDIO", [], ["OTHER"], False), "DISTANCE_DURATION")

    def test_jumping_cardio_is_time_only(self):
        self.assertEqual(build.log_type("Jumping Jacks", "CARDIO", [], ["BODYWEIGHT"], False), "DURATION")

    def test_planks_with_movement_are_reps(self):
        self.assertEqual(build.log_type("Push-Up to Side Plank", "STRENGTH", [], ["BODYWEIGHT"], True), "BODYWEIGHT_REPS")


class HandWrittenPairs(unittest.TestCase):
    def test_same_list_folds_two_exercemus_entries(self):
        a = ex("exm:squat-with-bands", "Squat with Bands", ["BAND"], ["QUADS"], source="exm")
        b = ex("exm:squats-with-bands", "Squats - With Bands", ["BAND"], ["QUADS"], source="exm", video="https://example.com/v")
        merged, matches, _ = build.merge([], [a, b], {"same": {"exm:squats-with-bands": "exm:squat-with-bands"}})
        # the rules already fold them; the list must not fail when its pair is gone
        self.assertEqual(len(merged), 1)

    def test_same_list_ignores_ids_that_no_longer_exist(self):
        merged, _, _ = build.merge([ex("rdb:a", "A", ["CABLE"], ["ABS"])], [], {"same": {"exm:gone": "rdb:a"}})
        self.assertEqual(len(merged), 1)
