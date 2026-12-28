"""Turns free-exercise-db's exercises.json (public domain text; pictures not used) into the app's asset.
Usage: python3 -I make_library.py exercises.json ../app/src/main/assets/exercises.json"""
import json, sys
# The plan's names for these lifts, so that both ways of adding one share a history.
OURS = {"Barbell Squat": "Back squat", "Romanian Deadlift": "Romanian deadlift", "Wide-Grip Lat Pulldown": "Lat pulldown",
        "Incline Dumbbell Press": "Dumbbell incline chest press", "Seated Cable Rows": "Cable row",
        "Dumbbell Shoulder Press": "Dumbbell shoulder press"}
src = json.load(open(sys.argv[1], encoding="utf-8"))
assert set(OURS) <= {x["name"] for x in src}
out, seen = [], set()
for x in src:
    name = OURS.get(x["name"], x["name"]).strip()
    if name.lower() in seen: continue
    seen.add(name.lower())
    out.append({"n": name, "a": x["name"] if x["name"] != name else "", "e": x["equipment"] or "",
                "m": x["primaryMuscles"], "s": x["secondaryMuscles"], "i": x["instructions"]})
out.sort(key=lambda x: x["n"].lower())
json.dump(out, open(sys.argv[2], "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
print(len(out))
