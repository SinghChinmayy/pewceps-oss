#!/usr/bin/env python3
"""Builds the Pewceps exercise seed from the RepDB and exercemus source files.

    python3 tool/exercise-seed/build.py            # writes the seed and the images into :feature:workouts assets
    python3 tool/exercise-seed/build.py --check    # exits 1 if the committed seed is out of date

Standard library only. Reads tool/exercise-seed/sources/ (see its README for versions and licence rules).
Merge rules: RepDB is the base (text, images, specific muscles, machines). exercemus adds video links, aliases and the
exercises RepDB does not have. A value with no mapping stops the build, so nothing is silently dropped.
"""
import hashlib
import json
import re
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
SOURCES = HERE / "sources"
ASSETS = HERE.parent.parent / "feature" / "workouts" / "src" / "main" / "assets" / "exercises"

# ---------------------------------------------------------------------------------------------------------------------
# Mappings. Our enums are the right-hand sides.

EQUIPMENT = ["BODYWEIGHT", "BARBELL", "EZ_BAR", "DUMBBELL", "KETTLEBELL", "CABLE", "MACHINE", "BAND", "BENCH",
             "PULL_UP_BAR", "CARDIO_MACHINE", "OTHER"]

RDB_EQUIPMENT = {
    "dumbbell": "DUMBBELL", "barbell": "BARBELL", "trap_bar": "BARBELL", "plates": "BARBELL", "ez_bar": "EZ_BAR",
    "kettlebell": "KETTLEBELL", "cable": "CABLE", "pull_up_bar": "PULL_UP_BAR", "dip_station": "PULL_UP_BAR",
    "rings": "PULL_UP_BAR", "resistance_band": "BAND", "loop_band": "BAND", "flat_bench": "BENCH",
    "smith_machine": "MACHINE", "leg_press": "MACHINE", "leg_curl": "MACHINE", "leg_extension": "MACHINE",
    "hack_squat": "MACHINE", "pec_deck": "MACHINE", "glute_ham_developer": "MACHINE",
    "treadmill": "CARDIO_MACHINE", "bicycle": "CARDIO_MACHINE", "elliptical": "CARDIO_MACHINE",
    "rower": "CARDIO_MACHINE", "ski_erg": "CARDIO_MACHINE", "stair_climber": "CARDIO_MACHINE",
    "stationary_bike": "CARDIO_MACHINE", "air_bike": "CARDIO_MACHINE",
    "suspension_trainer": "OTHER", "bosu_ball": "OTHER", "stability_ball": "OTHER", "battle_rope": "OTHER",
    "plyo_box": "OTHER", "sled": "OTHER", "ab_wheel": "OTHER", "medicine_ball": "OTHER", "slam_ball": "OTHER",
    "climbing_rope": "OTHER", "sandbag": "OTHER", "wall_ball": "OTHER", "wrist_roller": "OTHER", "jump_rope": "OTHER",
}
EXM_EQUIPMENT = {
    "none": "BODYWEIGHT", "ez curl bar": "EZ_BAR", "barbell": "BARBELL", "dumbbell": "DUMBBELL", "gym mat": "OTHER",
    "exercise ball": "OTHER", "medicine ball": "OTHER", "pull-up bar": "PULL_UP_BAR", "bench": "BENCH",
    "incline bench": "BENCH", "kettlebell": "KETTLEBELL", "machine": "MACHINE", "cable": "CABLE", "bands": "BAND",
    "foam roll": "OTHER", "other": "OTHER",
}

MUSCLES = ["CHEST", "SHOULDERS", "LATS", "UPPER_BACK", "LOWER_BACK", "TRAPS", "BICEPS", "TRICEPS", "FOREARMS", "ABS",
           "OBLIQUES", "GLUTES", "QUADS", "HAMSTRINGS", "CALVES", "ADDUCTORS", "ABDUCTORS", "HIP_FLEXORS", "NECK"]

RDB_MUSCLE = {
    "pectoralis_major": "CHEST", "latissimus_dorsi": "LATS", "anterior_deltoid": "SHOULDERS",
    "lateral_deltoid": "SHOULDERS", "posterior_deltoid": "SHOULDERS", "infraspinatus_teres_minor": "SHOULDERS",
    "rhomboids": "UPPER_BACK", "trapezius": "TRAPS", "erector_spinae": "LOWER_BACK", "quadratus_lumborum": "LOWER_BACK",
    "biceps_brachii": "BICEPS", "brachialis": "BICEPS", "triceps_brachii": "TRICEPS", "forearm_flexors": "FOREARMS",
    "forearm_extensors": "FOREARMS", "brachioradialis": "FOREARMS", "rectus_abdominis": "ABS",
    "transverse_abdominis": "ABS", "obliques": "OBLIQUES", "gluteus_maximus": "GLUTES", "gluteus_medius": "GLUTES",
    "quadriceps": "QUADS", "hamstrings": "HAMSTRINGS", "gastrocnemius": "CALVES", "soleus": "CALVES",
    "tibialis_anterior": "CALVES", "serratus_anterior": "CHEST", "forearms": "FOREARMS", "supraspinatus": "SHOULDERS",
    "adductors": "ADDUCTORS", "abductors": "ABDUCTORS", "hip_flexors": "HIP_FLEXORS",
}
EXM_MUSCLE = {
    "forearms": "FOREARMS", "abductors": "ABDUCTORS", "adductors": "ADDUCTORS", "middle back": "UPPER_BACK",
    "neck": "NECK", "biceps": "BICEPS", "shoulders": "SHOULDERS", "serratus anterior": "CHEST", "chest": "CHEST",
    "triceps": "TRICEPS", "abs": "ABS", "calves": "CALVES", "glutes": "GLUTES", "traps": "TRAPS", "quads": "QUADS",
    "hamstrings": "HAMSTRINGS", "lats": "LATS", "brachialis": "BICEPS", "obliques": "OBLIQUES", "soleus": "CALVES",
    "lower back": "LOWER_BACK",
}

CATEGORY = {"strength": "STRENGTH", "stretching": "STRETCHING", "cardio": "CARDIO", "olympic": "OLYMPIC",
            "olympic weightlifting": "OLYMPIC", "plyometrics": "PLYOMETRICS", "strongman": "STRONGMAN",
            "crossfit": "STRENGTH", "calisthenics": "STRENGTH", "powerlifting": "STRENGTH"}

LOG_TYPES = ["WEIGHT_REPS", "BODYWEIGHT_REPS", "ASSISTED_REPS", "DURATION", "DISTANCE_DURATION"]
STATIC_WORDS = re.compile(r"\b(plank|hold|isometric|wall sit|hang|bridge hold|l-sit|stretch)\b", re.I)
MOVING_WORDS = re.compile(r"\b(push[- ]?up|dip|dips|jack|row|pull|climber|reach)\b", re.I)
DISTANCE_WORDS = re.compile(r"\b(run|running|jog|jogging|walk|walking|treadmill|stairmaster|stair|cycl\w*|bike|biking|rowing|elliptical|swim\w*|ski)\b", re.I)
NOT_DISTANCE_WORDS = re.compile(r"\b(jump|rope|skipping|burpee|jacks?|battle|slam|mountain)\b", re.I)
EQUIPMENT_WORDS = {"barbell", "dumbbell", "cable", "machine", "kettlebell", "band", "banded", "ez", "bar", "smith",
                   "bodyweight", "lever", "with", "the", "a", "on", "of", "and", "w", "attachment", "rope", "v"}


class MappingError(Exception):
    pass


def tokens(name):
    s = name.lower().replace("-", " ").replace("/", " ").replace("&", " and ")
    s = re.sub(r"[^a-z0-9 ]", " ", s)
    out = []
    for w in s.split():
        if len(w) > 3:
            if re.search(r"(sses|xes|ches|shes)$", w):
                w = w[:-2]
            elif w.endswith("s") and not w.endswith("ss"):
                w = w[:-1]
        out.append(w)
    return out


def match_key(name):
    """Order-free key without equipment and filler words, so 'Cable Tricep Pushdown' equals 'Triceps Pushdown'."""
    return frozenset(w for w in tokens(name) if w not in EQUIPMENT_WORDS)


def slug(name):
    return re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")


def rdb_equipment(value):
    """RepDB names every machine as <something>_machine, so the suffix is the rule; the table covers the rest."""
    if value in RDB_EQUIPMENT:
        return RDB_EQUIPMENT[value]
    if value and value.endswith("_machine"):
        return "MACHINE"
    return None


def map_all(values, table, kind, who):
    out, missing = [], []
    for v in values:
        if v is None:
            continue
        mapped = rdb_equipment(v) if table is RDB_EQUIPMENT else table.get(v)
        if mapped:
            if mapped not in out:
                out.append(mapped)
        else:
            missing.append(v)
    if missing:
        raise MappingError(f"{who}: no {kind} mapping for {sorted(set(missing))}")
    return out


def name_equipment(name, equipment):
    """Adds equipment the name states but the source's tag leaves out (the sources are inconsistent)."""
    out = list(equipment)
    low = name.lower()
    hints = [(r"\bbands?\b|\bbanded\b", "BAND", r"\bit band\b"), (r"\bez[- ]?bar\b|\bez curl\b", "EZ_BAR", None),
             (r"\bsmith\b", "MACHINE", None), (r"\bdumbbells?\b", "DUMBBELL", None),
             (r"\bbarbell\b", "BARBELL", None), (r"\bkettlebells?\b", "KETTLEBELL", None), (r"\bcable\b", "CABLE", None)]
    for pattern, value, exclude in hints:
        if re.search(pattern, low) and not (exclude and re.search(exclude, low)) and value not in out:
            out.append(value)
    if len(out) > 1 and "BODYWEIGHT" in out and out != ["BODYWEIGHT"]:
        out.remove("BODYWEIGHT")
    return out


def log_type(name, category, equipment_raw, equipment, is_bodyweight, force_type=None):
    if category == "STRETCHING":
        return "DURATION"
    if "assisted_pullup_machine" in (equipment_raw or []) or re.search(r"\bassisted\b.*\b(pull|chin|dip)", name, re.I):
        return "ASSISTED_REPS"
    if category == "CARDIO":
        if "CARDIO_MACHINE" in equipment or (DISTANCE_WORDS.search(name) and not NOT_DISTANCE_WORDS.search(name)):
            return "DISTANCE_DURATION"
        return "DURATION"
    if (STATIC_WORDS.search(name) and not MOVING_WORDS.search(name)) or force_type == "static":
        return "DURATION"
    if is_bodyweight or equipment in (["BODYWEIGHT"], ["PULL_UP_BAR"], ["BODYWEIGHT", "PULL_UP_BAR"]):
        return "BODYWEIGHT_REPS"
    return "WEIGHT_REPS"


# ---------------------------------------------------------------------------------------------------------------------
# Readers

def read_repdb():
    data = json.loads((SOURCES / "repdb" / "exercises.json").read_text())
    out = []
    for e in data["exercises"]:
        who = f"repdb:{e['id']}"
        eq_raw = e.get("equipment")
        equipment = name_equipment(e["name_en"], map_all([eq_raw], RDB_EQUIPMENT, "equipment", who) or ["BODYWEIGHT"])
        primary = map_all(e.get("primary_muscles", []), RDB_MUSCLE, "muscle", who)
        secondary = [m for m in map_all(e.get("secondary_muscles") or [], RDB_MUSCLE, "muscle", who) if m not in primary]
        category = CATEGORY[e["category"]]
        images = (e.get("images") or {}).get("flat") or {}
        out.append({
            "id": f"rdb:{e['id']}", "name": e["name_en"].strip(), "aliases": [], "source": "rdb",
            "equipment": equipment, "equipmentDetail": eq_raw.replace("_", " ") if eq_raw else None,
            "primaryMuscles": primary, "secondaryMuscles": secondary,
            "primaryDetail": e.get("primary_muscles", []), "secondaryDetail": e.get("secondary_muscles") or [],
            "logType": log_type(e["name_en"], category, [eq_raw] if eq_raw else [], equipment,
                                bool(e.get("is_bodyweight")), e.get("force_type")),
            "category": category, "difficulty": (e.get("difficulty") or "").upper() or None,
            "mechanic": (e.get("mechanic") or "").upper() or None,
            "description": (e.get("description_en") or "").strip(), "instructions": e.get("instructions_en") or [],
            "tips": e.get("tips_en") or [], "video": None,
            "images": {k: Path(v).name for k, v in images.items()}, "license": None,
        })
    return out


def read_exercemus():
    data = json.loads((SOURCES / "exercemus" / "exercises.json").read_text())
    out = []
    for e in data["exercises"]:
        who = f"exm:{e['name']}"
        equipment = name_equipment(e["name"], map_all(e.get("equipment", []), EXM_EQUIPMENT, "equipment", who) or ["BODYWEIGHT"])
        primary = map_all(e.get("primary_muscles", []), EXM_MUSCLE, "muscle", who)
        secondary = [m for m in map_all(e.get("secondary_muscles", []), EXM_MUSCLE, "muscle", who) if m not in primary]
        category = CATEGORY[e["category"]]
        lic = e.get("license")
        out.append({
            "id": f"exm:{slug(e['name'])}", "name": e["name"].strip(), "aliases": list(e.get("aliases") or []),
            "source": "exm", "equipment": equipment, "equipmentDetail": None,
            "primaryMuscles": primary, "secondaryMuscles": secondary,
            "primaryDetail": e.get("primary_muscles", []), "secondaryDetail": e.get("secondary_muscles", []),
            "logType": log_type(e["name"], category, [], equipment, False),
            "category": category, "difficulty": None, "mechanic": None,
            "description": (e.get("description") or "").strip(), "instructions": e.get("instructions") or [],
            "tips": e.get("tips") or [], "video": e.get("video"), "images": {},
            "license": ({"author": e.get("license_author"), "name": lic.get("short_name"), "url": lic.get("url")}
                        if lic else None),
        })
    return out


# ---------------------------------------------------------------------------------------------------------------------
# Merge

def group_of(muscles):
    return muscles[0] if muscles else None


GEAR = {"band": "band", "bands": "band", "banded": "band", "ez": "ez", "smith": "smith", "machine": "machine",
        "cable": "cable", "dumbbell": "dumbbell", "db": "dumbbell", "barbell": "barbell", "kettlebell": "kettlebell"}


def gear(name):
    return {GEAR[w] for w in tokens(name) if w in GEAR}


def compatible_gear(a, b):
    """Names must not disagree about band, or about which kind of equipment: Smith machine is not a plain machine, EZ bar is not a barbell."""
    ga, gb = gear(a), gear(b)
    if ("band" in ga) != ("band" in gb):
        return False
    ga, gb = ga - {"band"}, gb - {"band"}
    if "smith" in ga ^ gb or "ez" in ga ^ gb:
        return False
    if ga and gb and not ga & gb:
        return False  # both names state the equipment and they differ: Dumbbell Bench Press is not Barbell Bench Press
    return True


# Accessories that many exercises share; a match on these alone says nothing about the main equipment.
SHARED_EQUIPMENT = {"BENCH", "BODYWEIGHT"}


def fold(target, x):
    """Folds exercise x into target: video, aliases, licence. Equipment is unioned."""
    target["source"] = "rdb+exm" if {target["source"][:3], x["source"][:3]} == {"rdb", "exm"} else target["source"]
    if x["video"] and not target["video"]:
        target["video"] = x["video"]
    names = {target["name"].lower()} | {a.lower() for a in target["aliases"]}
    for a in [x["name"]] + x["aliases"]:
        if a.lower() not in names:
            target["aliases"].append(a)
            names.add(a.lower())
    for q in x["equipment"]:
        if q not in target["equipment"]:
            target["equipment"].append(q)
    if x["license"] and not target["license"]:
        target["license"] = x["license"]
    for k, v in x["images"].items():
        target["images"].setdefault(k, v)
    if not target["description"] and x["description"]:
        target["description"] = x["description"]
    if not target["instructions"] and x["instructions"]:
        target["instructions"] = x["instructions"]


def merge(rdb, exm, aliases):
    """RepDB first; an exercemus entry that matches one is folded into it, the rest are added. Then the hand-written pairs."""
    by_key = {}
    for r in rdb:
        by_key.setdefault(match_key(r["name"]), []).append(r)
    by_name = {}
    for r in rdb:
        by_name.setdefault(r["name"].lower(), r)
    not_same = {tuple(p) for p in aliases.get("not_same", [])}
    merged, matches, only_exm = list(rdb), [], []
    for x in exm:
        target = None
        for cand in by_key.get(match_key(x["name"]), []):
            if (x["id"], cand["id"]) in not_same or not compatible_gear(x["name"], cand["name"]):
                continue
            shared = set(x["equipment"]) & set(cand["equipment"])
            if shared - SHARED_EQUIPMENT or shared == set(x["equipment"]) == set(cand["equipment"]):
                target = cand
                break
        if target is None:
            same_name = by_name.get(x["name"].lower())
            if same_name and (x["id"], same_name["id"]) not in not_same:
                target = same_name  # identical name: one exercise (the sources often disagree on muscle and equipment)
        if target is None:
            merged.append(x)
            only_exm.append(x["id"])
            continue
        matches.append((x["id"], target["id"], x["name"], target["name"]))
        fold(target, x)
    by_id = {e["id"]: e for e in merged}
    for gone_id, keep_id in aliases.get("same", {}).items():
        gone, keep = by_id.get(gone_id), by_id.get(keep_id)
        if gone is None or keep is None or gone is keep:
            continue  # already merged by the rules, or removed from a source
        fold(keep, gone)
        merged.remove(gone)
        del by_id[gone_id]
        if gone_id in only_exm:
            only_exm.remove(gone_id)
        matches.append((gone_id, keep_id, gone["name"], keep["name"]))
    return merged, matches, only_exm


def near_duplicates(items):
    """Pairs with the same primary muscle and 80% shared words that were not merged. For a human to review once."""
    out = []
    keys = [(i, match_key(i["name"]), group_of(i["primaryMuscles"])) for i in items]
    for a in range(len(keys)):
        for b in range(a + 1, len(keys)):
            (x, kx, gx), (y, ky, gy) = keys[a], keys[b]
            if gx != gy or not kx or not ky or kx == ky:
                continue
            if len(kx & ky) / len(kx | ky) >= 0.8:
                out.append((x["id"], y["id"], x["name"], y["name"]))
    return out


# ---------------------------------------------------------------------------------------------------------------------

def build():
    aliases_path = HERE / "aliases.json"
    aliases = json.loads(aliases_path.read_text()) if aliases_path.exists() else {}
    rdb, exm = read_repdb(), read_exercemus()
    merged, matches, only_exm = merge(rdb, exm, aliases)
    merged.sort(key=lambda e: (e["name"].lower(), e["id"]))
    ids = [e["id"] for e in merged]
    assert len(ids) == len(set(ids)), "duplicate ids"
    body = json.dumps(merged, ensure_ascii=False, separators=(",", ":"), sort_keys=True)
    version = hashlib.sha256(body.encode()).hexdigest()[:12]
    seed = {"schema": 1, "seedVersion": version, "count": len(merged),
            "sources": {"repdb": "240f802 (2026-11-27)", "exercemus": "0ee5b74 (2025-07-31)"},
            "exercises": merged}
    report = [f"exercises: {len(merged)} (RepDB {len(rdb)}, exercemus {len(exm)})",
              f"merged pairs: {len(matches)}, exercemus only: {len(only_exm)}",
              f"seed version: {version}", "", "merged pairs (exercemus -> RepDB):"]
    report += [f"  {a} -> {b}   [{an} | {bn}]" for a, b, an, bn in matches]
    report += ["", "near duplicates not merged (review once, then add to aliases.json 'same' or 'not_same'):"]
    report += [f"  {a} ~ {b}   [{an} | {bn}]" for a, b, an, bn in near_duplicates(merged)]
    return seed, "\n".join(report) + "\n"


def write(seed, report):
    ASSETS.mkdir(parents=True, exist_ok=True)
    (ASSETS / "seed.json").write_text(json.dumps(seed, ensure_ascii=False, separators=(",", ":"), sort_keys=True))
    (ASSETS / "seed.version").write_text(seed["seedVersion"] + "\n")
    img_dir = ASSETS / "img"
    if img_dir.exists():
        shutil.rmtree(img_dir)
    img_dir.mkdir()
    used = sorted({f for e in seed["exercises"] for f in e["images"].values()})
    for f in used:
        shutil.copyfile(SOURCES / "repdb" / "flat" / f, img_dir / f)
    (HERE / "report.txt").write_text(report)
    return len(used)


def main(argv):
    seed, report = build()
    if "--check" in argv:
        current = ASSETS / "seed.json"
        wanted = json.dumps(seed, ensure_ascii=False, separators=(",", ":"), sort_keys=True)
        if not current.exists() or current.read_text() != wanted:
            print("seed is out of date: run python3 tool/exercise-seed/build.py")
            return 1
        print("seed is up to date")
        return 0
    n = write(seed, report)
    print(report.split("\n\n")[0])
    print(f"wrote {ASSETS / 'seed.json'} and {n} images")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except MappingError as err:
        print(f"MAPPING ERROR: {err}")
        sys.exit(2)
