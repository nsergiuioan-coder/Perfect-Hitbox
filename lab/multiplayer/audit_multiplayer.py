"""Recompute the alpha.28 multiplayer measurements from the exported test data."""
import argparse
from collections import Counter
import json
from math import isclose
from pathlib import Path
from statistics import mean

from audit_pulse import read, require, rows, sha


def settings(folder, digest, mode):
    cfg = read(folder / "setup.json")
    require(cfg["sha256"] == digest and cfg["mode"] == mode, "Wrong JAR or test mode")
    require(cfg["visual_sync"] and not cfg["server_only"] and cfg["generation"] == "poses-v15",
            "Unexpected mode")
    require(len(cfg["profiles"]) == 320, "Missing profiles")
    return cfg


def combat(folder, digest, cold=False):
    cfg = settings(folder, digest, "accuracy")
    require(cfg["travel"] == 1.65 and len(cfg["transitions"]) == 2 and bool(cfg.get("cold_clock")) == cold, "Unexpected combat inputs")
    events = rows(folder / "results.csv")
    delays = (0,) if cold else (0, 30, 60, 100, 150, 250)
    modes = ("moving", "gap", "static")
    expected = [f"{delay},{reach},minecraft:guardian,{mode}" for delay in delays
                for reach in (3, 12, 16, 20) for mode in modes]
    require(cfg["cases"] == expected == (folder / "cases").read_text().splitlines(), "Case list")
    result = {d: {m: Counter() for m in modes} for d in delays}
    for i, (row, case) in enumerate(zip(events, expected, strict=True)):
        require(int(row["case"]) == i and case == ",".join(row[k] for k in ("rtt", "reach", "kind", "mode")),
                "Case order")
        n, hits, misses, probes = [int(row[k]) for k in ("sent", "accepted", "misses", "probes")]
        require(0 <= hits <= n <= probes and hits + misses == n, "Invalid attack counts")
        result[int(row["rtt"])][row["mode"]].update(sent=n, accepted=hits, probes=probes)
    for d, group in result.items():
        for mode, counts in group.items():
            rate = counts["accepted"] / counts["sent"] if counts["sent"] else None
            counts["rate"] = rate
            counts["meetsTarget"] = None if d > 150 or rate is None else (
                rate <= .001 if mode == "gap" else rate >= .99)
    return result


def pair(folder, digest, order):
    cfg = settings(folder, digest, "perf")
    require(cfg["order"] == order and cfg["guardians"] and cfg["reach"] == 16, "Performance setup")
    require(cfg["scenes"] == ["32", "100"], "Scene list")
    for key in ("game-mods.json", "client-mods.json"):
        mods = read(folder / "on" / key)
        require(mods.pop(cfg["product"]) == digest and mods == read(folder / "off" / key), "Unmatched mods")
    result = {}
    for i, size in enumerate(cfg["scenes"]):
        scores = result[size] = {}
        for side in ("off", "on"):
            path = folder / side
            frames = [int(r["frame_ns"]) for r in rows(path / f"frames{i}.csv")]
            ticks = rows(path / f"ticks{i}.csv")
            active = [int(t["active_ns"]) for t in ticks]
            intervals = [int(t["interval_ns"]) for t in ticks]
            require(min(frames) > 0 and sum(frames) >= cfg["seconds"] * 1e9, "Incomplete rendering")
            require(min(active + intervals) > 0 and len(ticks) >= 10, "Incomplete tick timings")
            metrics = read(path / "metrics.json")[size]
            require(metrics["moving"] == metrics["count"] == int(size), "Unmatched crowd")
            require(metrics["sent"] == metrics["accepted"] > 0, "Focus attacks")
            scores[side] = dict(fps=1e9 / mean(frames), mspt=mean(active) / 1e6, tps=1e9 / mean(intervals))
            for name, value in scores[side].items():
                require(isclose(value, metrics[name]), f"Metric mismatch {name}")
        attempts, hits, broken = map(int, (folder / "on" / f"direct{i}").read_text().split(","))
        require(0 < hits <= attempts and not broken, "Render traversal")
        scores["active"] = int((folder / "on" / f"dynamic{i}").read_text())
        scores["complete"] = scores["active"] == int(size)
        scores["lossPct"] = 100 * (1 - scores["on"]["fps"] / scores["off"]["fps"])
        scores["msptChangePct"] = 100 * (scores["on"]["mspt"] / scores["off"]["mspt"] - 1)
    return result


def paired(first, second, digest):
    a, b = [settings(folder, digest, "perf") for folder in (first, second)]
    for key in ("warm", "seconds", "profiles", "transitions", "sources"):
        require(a[key] == b[key], "Mismatched paired setting " + key)
    runs = [pair(first, digest, "off,on"), pair(second, digest, "on,off")]
    combined = {}
    for size in a["scenes"]:
        # Equal measurement windows. Keep individual results, including order effects.
        def ratio(key):
            return sum(r[size]["on"][key] for r in runs) / sum(r[size]["off"][key] for r in runs)
        combined[size] = dict(complete=all(r[size]["complete"] for r in runs),
                              lossPct=100 * (1 - ratio("fps")), msptChangePct=100 * (ratio("mspt") - 1))
    return dict(runs=runs, combined=combined)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("results", type=Path)
    args = parser.parse_args()
    digest = sha(args.jar)
    root = args.results
    print(json.dumps(dict(sha256=digest, attacks=combat(root / "combat28", digest),
                          performance=paired(root / "perf/fps28", root / "perf/reverse28", digest)), indent=2))
