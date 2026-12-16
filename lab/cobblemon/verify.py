"""Recompute the published grid scores using only the Python standard library."""
from collections import Counter
import csv
from pathlib import Path

root = Path(__file__).resolve().parent

def load(name):
    with (root / name).open(encoding="utf-8", newline="") as stream:
        rows = list(csv.DictReader(stream))
    data = {r["species"]: r for r in rows}
    assert len(data) == len(rows) == 905
    return data

def evaluate(name, rows, key, reference):
    results = []
    for species, sample in rows.items():
        ref = reference[species]["ref"]
        mask = sample[key]
        assert len(ref) == len(mask) == 121 and set(mask + ref) == {"0", "1"}
        pairs = Counter(zip(ref, mask))
        results.append((pairs["0", "1"], pairs["1", "0"]))
    passed = sum(fp + fn <= 1 for fp, fn in results)
    fp, fn = map(sum, zip(*results))
    print(name, "passed", passed, "agreement", round(100*(1-(fp+fn)/109505), 4), "FP", fp, "FN", fn)
    return passed, fp, fn

baseline = load("baseline.csv")
initial = load("first-encounter.csv")
fresh = load("fresh.csv")
isolated = load("dedicated.csv")
grouped = load("dedicated-grouped.csv")
assert baseline.keys() == initial.keys() == fresh.keys() == isolated.keys() == grouped.keys()
for rows in [baseline, initial, fresh]:
    for row in rows.values():
        assert row["eligible"] == "true" and row["status"] == "ok" and row["invalid"] == "0"
        assert int(row["faces"]) > 0
        if rows is not initial:
            assert "1" in row["ref"]
        assert row["clientWidth"] == row["serverWidth"] and row["clientHeight"] == row["serverHeight"]
for k, row in fresh.items():
    for run in [isolated, grouped]:
        assert run[k]["width"] == row["serverWidth"] and run[k]["height"] == row["serverHeight"]
    assert grouped[k]["mask"] == row["serverMask"]
assert sum((r["serverWidth"],r["serverHeight"]) != (initial[k]["serverWidth"],initial[k]["serverHeight"]) for k,r in fresh.items()) == 896
assert sum(r["profile"]=="true" for r in fresh.values()) == 889
assert evaluate("0.5.3 integrated", baseline, "serverMask", baseline) == (1, 16333, 19601)
assert sum("1" not in row["ref"] for row in initial.values()) == 1
assert evaluate("0.5.5 client", fresh, "client", fresh) == (905, 0, 0)
assert evaluate("0.5.5 integrated", fresh, "serverMask", fresh) == (306, 4111, 2404)
assert evaluate("0.5.5 dedicated isolated", isolated, "mask", fresh) == (306, 4115, 2378)
assert evaluate("0.5.5 dedicated grouped", grouped, "mask", fresh) == (306, 4111, 2404)
