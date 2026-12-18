"""Recheck a complete alpha.29 archive from the supplied JAR and raw measurements."""
import argparse
import json
from pathlib import Path
from statistics import mean, median
from audit_multiplayer import combat, paired
from audit_panels import guard, panel
from audit_pulse import read, require, rows, sha
from audit_layers import legacy
from integrated import cases, summarize


def historical(path, digest):
    mods = read(path / "mods.json")
    require(mods.get("perfecthitbox-0.6.0-alpha.29.jar") == digest, "Different legacy JAR")
    changed = legacy(path)
    data = rows(path / "grid.csv")
    ids = {r["id"] for r in data}
    errors = {}
    for kind in ids:
        records = [r for r in data if r["id"] == kind and r["fp"]]
        require(sorted(int(r["pose"]) for r in records) == list(range(6)), "Incomplete pose grid")
        for r in records:
            require(sum(int(r[k]) for k in ("tp", "tn", "fp", "fn")) == 121, "Incomplete ray grid")
        errors[kind] = sum(int(r["fp"]) + int(r["fn"]) for r in records)
    return dict(types=len(ids), rows=len(data), changed=changed,
                rays=726*len(ids), errors=sum(errors.values()),
                above99=sum(score <= 7 for score in errors.values()))


def integrated(root, digest):
    groups = {}
    for scene in ("probes", "vanilla", "pack"):
        path = root / scene
        cfg = read(path / "config.json")
        require(cfg["sha256"] == digest and cfg["mode"] == scene, "Unexpected integrated run")
        records = rows(path / "link.csv")
        ids, probes = cases(scene)
        require([r["name"] for r in records] == ids, "Integrated cases missing or reordered")
        if probes:
            require([r["aim"] for r in records] == [r["aim"] for r in probes], "Probe order")
        groups[scene] = summarize(scene, records)
        require(groups[scene] == read(path / "summary.json"), "Integrated totals mismatch")
    return groups


def tick_cost(perf):
    # PerfServer stores the cumulative number of confirmed attacks at tick end.
    result = {}
    for i, size in enumerate(("32","100")):
        scene = result[size] = {}
        for side in ("off","on"):
            groups = {"attack": [], "other": []}
            for run in ("fps29","reverse29"):
                folder = perf / run / side
                prev = 0
                for row in rows(folder / f"ticks{i}.csv"):
                    count = int(row["accepted"])
                    require(0 <= count-prev <= 1, "Missing or batched attack count")
                    active, body = int(row["active_ns"]), int(row["tick_ns"])
                    require(0 < body <= active, "Invalid timing")
                    groups["attack" if count > prev else "other"].append((active, body))
                    prev = count
                require(prev == read(folder / "metrics.json")[size]["accepted"], "Tick count mismatch")
            scene[side] = {}
            for name, ticks in groups.items():
                active, body = zip(*ticks)
                scene[side][name] = dict(ticks=len(ticks), meanMs=mean(active)/1e6,
                    medianMs=median(active)/1e6, tickBodyMs=mean(body)/1e6,
                    outsideBodyMs=(mean(active)-mean(body))/1e6)
    return result


def grid(path, digest, isolated=False):
    cfg = read(path / "setup.json")
    rates = rows(path / "rates.csv")
    flags = rows(path / "eligibility.csv")
    require(all(cfg[key] == isolated for key in ("solo", "dispatcher", "nearOrigin")), "Wrong scene")
    require(len(set(cfg["ids"])) == len(rates), "Duplicate mob")
    excluded = {}
    valid = {kind: [] for kind in cfg["ids"]}
    for i, (row, flag) in enumerate(zip(rates, flags, strict=True)):
        kind = row["id"]
        require(row["index"] == str(i) and all(row[k] == flag[k] for k in ("index", "id", "uuid")),
                "Different entity")
        if flag["pickable"] == "0" or flag["attackable"] == "0":
            excluded[kind] = "non-selectable"
        elif int(row["blocked"]):
            excluded[kind] = "obstruction"
        else:
            require(row["finalize"] == "COMMAND" and int(row["tp"]) + int(row["fn"]) > 0,
                    "Uninitialized or empty sample")
            valid[kind] = [dict(index=i, errors=int(row["fp"]) + int(row["fn"]))]
    evaluated = read(path / "evaluated.json")
    require(excluded == evaluated["excluded"] and valid == evaluated["samples"], "Invalid exclusions")
    return panel(path, digest)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("results", type=Path)
    args = parser.parse_args()
    digest = sha(args.jar)
    root = args.results
    excluded = read(root / "all29/evaluated.json")["excluded"]
    require(read(root / "isolated29/setup.json")["ids"] == [k for k, v in excluded.items() if v == "obstruction"],
            "Isolated run does not cover the obstructed types")
    tests = read(root / "tests.json")
    require(tests and all(int(t[k]) == 0 for t in tests for k in ("failures", "errors", "skipped")),
            "Incomplete core tests")
    print(json.dumps(dict(sha256=digest, tests=sum(int(t["tests"]) for t in tests),
                          attacks=combat(root / "combat29", digest),
                          performance=paired(root / "perf/fps29", root / "perf/reverse29", digest),
                          tickCost=tick_cost(root / "perf"),
                          guard=guard(root / "guard29", digest),
                          grid=grid(root / "all29", digest),
                          isolated=grid(root / "isolated29", digest, True),
                          historical=historical(root / "legacy", digest),
                          integrated=integrated(root / "integrated29", digest)), indent=2))


if __name__ == "__main__":
    main()
