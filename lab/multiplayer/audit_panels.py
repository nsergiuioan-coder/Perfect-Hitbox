"""Verify the stored alpha.28 panels, guard and interrupted clock test."""
import argparse
import json
from pathlib import Path
from audit_pulse import read, require, rows, sha
from audit_multiplayer import combat


def panel(folder, digest):
    cfg = read(folder / "setup.json")
    require(cfg["sha"] == digest and cfg["visualClient"] and cfg["visualServer"], "Panel settings")
    rates = rows(folder / "rates.csv")
    grid = rows(folder / "grid.csv")
    require([r["id"] for r in rates] == cfg["ids"] and len(grid) == 6 * len(rates), "Panel shape")
    scores = []
    for i, row in enumerate(rates):
        group = grid[6*i:6*i+6]
        require(len({r["pose"] for r in group}) == 6 and
                all(int(r["index"]) == i and r["id"] == row["id"] for r in group), "Wrong pose")
        masks = ["".join(r[k] for r in group) for k in ("total_mask", "client_mask", "originalMask")]
        require(all(len(s) == 726 and set(s) <= {"0", "1"} for s in masks), "Bad masks")
        errors, original = [sum(a != b for a, b in zip(masks[0], s)) for s in masks[1:]]
        require(errors == int(row["fp"]) + int(row["fn"]), "Grid errors disagree")
        scores.append((errors, original))
    if (folder / "evaluated.json").exists():
        data = read(folder / "evaluated.json")
        valid = [s for group in data["samples"].values() for s in group]
        require(all(s["errors"] == scores[s["index"]][0] for s in valid), "Different evaluated grid")
        scores = [scores[s["index"]] for s in valid]
    else:
        require(all(r["blocked"] == "0" and r["finalize"] == "COMMAND" for r in rates), "Blocked panel")
    return dict(measured=len(scores), excluded=len(rates) - len(scores), rays=726*len(scores),
                errors=sum(n for n, _ in scores), above99=sum(n <= 7 for n, _ in scores),
                originalAbove99=sum(n <= 7 for _, n in scores))


def persistence(root, digest):
    before, after = root / "fresh28", root / "restart28matched/replay"
    a, b = [read(run / "setup.json") for run in (before, after)]
    old, restored = [setup["profiles"]["poses-v15"] for setup in (a, b)]
    omitted = set(read(before / "omitted.json"))
    record = read(root / "restart28matched/persistence.json")
    require(a["ids"] == b["ids"] and len(a["ids"]) == 30 and len(omitted) == 12, "Import panel")
    require(len(old) == len(restored) == record["restored"] == 320 and old.keys() == restored.keys()
            and omitted <= old.keys() and all(restored[k] == old[k] for k in old.keys() - omitted), "Wrong cache")
    require(record["importBuild"] == record["restartBuild"] == digest and record["imported"] == len(omitted)
            and not record["operatorImport"] and record["equipmentMatched"] == record["ageMatched"] == 30, "Restart record")
    proof = root / "restart28matched/verification.json"
    if proof.exists():
        record_copy = read(proof)
        require(record_copy["generated"].keys() == omitted and old | record_copy["generated"] == restored,
                "Reopened profile hashes")
        for i, (entry, kind) in enumerate(zip(record_copy["cases"], a["ids"], strict=True)):
            require(entry["id"] == kind and b["equipment"][str(i)]["sha256"] == entry["fresh"]["sha256"],
                    "Spawn provenance")
            require(all(entry["fresh"][k] == entry["matched"][k] for k in ("baby", "leftHanded", "equipmentKey")),
                    "Mismatched spawn")
    first = panel(before, digest)
    second = panel(after, digest)
    require(all(second[k] == record[k] for k in ("rays", "errors", "above99")), "Restart totals")
    return dict(before=first, after=second, restored=len(restored), imported=len(omitted))


def guard(folder, digest):
    cfg = read(folder / "settings.json")
    result = read(folder / "summary.json")
    require(cfg["sha256"] == digest and cfg["mode"] == "live" and cfg["visual_sync"], "Guard settings")
    attempts = rows(folder / "remote.csv")
    require(len(attempts) == result["attempts"] and result["cases"] == 9, "Guard records")
    passed = {r["scenario"] for r in attempts if r["pass"] == "true" and r["witnessed"] == "true"}
    require(len(passed) == result["passed"], "Guard count")
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("results", type=Path)
    args = parser.parse_args()
    digest = sha(args.jar)
    root = args.results
    print(json.dumps(dict(sha256=digest, cache=persistence(root, digest),
                          guard=guard(root / "guard28", digest),
                          interruptedClock=combat(root / "cold28", digest, cold=True),
                          grid=panel(root / "all28", digest),
                          isolated=panel(root / "isolated28", digest)), indent=2))
