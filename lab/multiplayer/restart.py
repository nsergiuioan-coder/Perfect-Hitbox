"""Reopen the v15 cache after a completed operator import and replay the same equipment."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import sys

from audit_pulse import read, require, rows, sha


def hashes(directory):
    return {f.name: sha(f) for f in directory.glob("*.ph")}


def inputs(fresh):
    cfg = read(fresh / "setup.json")
    old = cfg["profiles"]["poses-v15"]
    imported = hashes(fresh / "imported")
    require(imported and set(imported) == set(read(fresh / "omitted.json")) <= old.keys(),
            "Incomplete import")
    log = (fresh / "server.log").read_text(errors="replace")
    require("SYNC_IMPORT completed and permissions reset" in log and "Game test server shutting down" in log,
            "Missing operator revocation or shutdown")
    return cfg, old, imported


def verify(fresh, restart):
    cfg, old, imported = inputs(fresh)
    restored = read(restart / "setup.json")
    log = (restart / "server.log").read_text(errors="replace")
    require("SYNC_IMPORT" not in log and "Unexpected admin" not in log and
            "All 1 required tests passed" in log, "Expected a new non-operator session")
    require(f"restored {len(old)} automatic profiles" in log and
            restored["profiles"]["poses-v15"] == old | imported, "Restored cache differs")
    for key in ("seed", "ids", "finalize", "settle", "visualClient", "visualServer",
                "continuous", "control", "solo", "nearOrigin", "visualNoise", "dispatcher"):
        require(cfg.get(key) == restored.get(key), "Mismatched setting " + key)
    same = set()
    for i in range(len(cfg["ids"])):
        sample = Path("samples") / f"server{i}.json"
        equip = restored["equipment"][str(i)]
        require(equip["applied"] and equip["sha256"] == sha(fresh / sample), "Equipment provenance")
        before, after = [read(run / sample)["spawn"] for run in (fresh, restart)]
        for key in ("baby", "equipmentKey", "leftHanded"):
            require(before[key] == after[key], f"Changed {key} at {i}")
        def riding(state):
            return state["isPassenger"], (state["vehicle"] or {}).get("type")
        if riding(before) == riding(after):
            same.add(i)
    original, replay = [rows(run / "grid.csv") for run in (fresh, restart)]
    diffs = [0, 0]
    errors = [0] * len(cfg["ids"])
    poses = set()
    for a, b in zip(original, replay, strict=True):
        i = int(b["index"])
        require(0 <= i < len(errors) and b["id"] == cfg["ids"][i] and
                all(a[k] == b[k] for k in ("index", "id", "pose")), "Different grid")
        poses.add((i, b["pose"]))
        require(len(b["total_mask"]) == len(b["client_mask"]) == 121, "Bad grid size")
        diffs[int(i not in same)] += sum(x != y for x, y in zip(a["total_mask"], b["total_mask"], strict=True))
        errors[i] += sum(x != y for x, y in zip(b["total_mask"], b["client_mask"], strict=True))
    require(len(poses) == len(replay) == 6 * len(errors) and
            all(sum(k == i for k, _ in poses) == 6 for i in range(len(errors))), "Incomplete panel")
    return dict(importBuild=cfg["sha"], restartBuild=restored["sha"], restored=len(old),
                imported=len(imported), operatorImport=False, equipmentMatched=len(errors), ageMatched=len(errors),
                changedMounts=len(errors)-len(same), changedRaysSameMount=diffs[0], changedRaysOtherMount=diffs[1],
                rays=len(replay)*121, errors=sum(errors), above99=sum(n <= 7 for n in errors))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for key in ("jar", "cache", "fresh", "mods", "out", "launch"):
        parser.add_argument("--"+key, required=True, type=Path)
    parser.add_argument("--runtime-log", type=Path)
    parser.add_argument("--hidden", required=True, action="store_true")
    args = parser.parse_args()
    cfg, old, imported = inputs(args.fresh)
    require(cfg["sha"] == sha(args.jar) and old == hashes(args.cache), "Unexpected product or cache")
    require(cfg["visualClient"] and cfg["visualServer"] and cfg["finalize"] and
            set(cfg["profiles"]) == {"poses-v15"}, "Expected a synchronized v15 panel")
    args.out.mkdir(parents=True, exist_ok=False)
    cache = args.out / "poses-v15"
    cache.mkdir()
    for name in old:
        source = args.fresh / "imported" if name in imported else args.cache
        shutil.copyfile(source / name, cache / name)
    require(hashes(cache) == old | imported, "Copy mismatch")
    equipment = args.out / "equipment.json"
    equipment.write_text(json.dumps({i: str((args.fresh / "samples" / f"server{i}.json").resolve())
                                      for i in range(len(cfg["ids"]))}), encoding="utf-8")
    ids = args.out / "ids.txt"
    ids.write_text("\n".join(cfg["ids"]), encoding="utf-8")
    replay = args.out / "replay"
    cmd = [sys.executable, "-B", Path(__file__).with_name("synced.py"), "--hidden", "--visual-sync",
           "--jar", args.jar, "--cache", cache, "--launch", args.launch, "--mods", args.mods,
           "--out", replay, "--seed", str(cfg["seed"]), "--settle", str(cfg["settle"]),
           "--equipment", equipment, "--replay-age", "--manifest", ids]
    if args.runtime_log:
        cmd += ["--runtime-log", args.runtime_log]
    for key, flag in (("continuous","--continuous"), ("control","--control"), ("solo","--solo"),
                      ("nearOrigin","--near-origin"), ("visualNoise","--visual-noise"), ("dispatcher","--dispatcher")):
        if cfg.get(key):
            cmd.append(flag)
    subprocess.run(cmd, check=True)
    result = json.dumps(verify(args.fresh, replay), indent=2)
    (args.out / "persistence.json").write_text(result, encoding="utf-8")
    print(result)


if __name__ == "__main__":
    main()
