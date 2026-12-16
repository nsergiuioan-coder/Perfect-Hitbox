"""Separate, hidden NeoForge clients for base game and previously frozen model."""
import argparse
import csv
import json
from pathlib import Path
import tempfile
from zipfile import ZipFile

from capture import DATA, LAB, ROOT, command, digest_file, prepare, verify
from hidden import hidden
from reference import _require_hash

OUT = ROOT / "build/evidence/acceptance"
HOLDOUT = "tensura:megalodon"


def verify_holdout():
    spec = DATA["holdout"]
    jar = LAB / spec["path"]
    _require_hash(jar.read_bytes(), spec["sha256"], str(jar))
    with ZipFile(jar) as source:
        for key in ("model", "animation"):
            item = spec[key]
            _require_hash(source.read(item["member"]), item["sha256"], key)


def probe(vanilla):
    verify_holdout()
    OUT.mkdir(parents=True, exist_ok=True)
    label = "vanilla" if vanilla else "holdout"
    with tempfile.TemporaryDirectory(dir=ROOT / "build") as tmp:
        game = prepare(Path(tmp), "Inventory.java")
        mods = game / "mods"
        jar = mods / "perfecthitbox.jar"
        digest = digest_file(jar)
        if vanilla:
            for file in mods.glob("*.jar"):
                if file.name not in ("fixture.jar", "perfecthitbox.jar"):
                    file.rename(Path(tmp) / file.name)
        try:
            hidden(command({"inventory": "minecraft" if vanilla else HOLDOUT}), game, OUT / (label + ".log"))
        finally:
            verify()
        if digest_file(jar) != digest:
            raise ValueError("JAR changed during inventory capture")
        rows = json.loads((game / "inventory.json").read_bytes())
        meta = dict(product_sha256=digest, mods=sorted(p.name for p in mods.iterdir()), types=rows)
        if vanilla:
            meta["baked_cow"] = json.loads((game / "baked-cow.json").read_bytes())
            with (OUT / "vanilla.csv").open("w", newline="", encoding="utf-8") as file:
                table = csv.DictWriter(file, ["id", "status", "faces", "vertices", "multipart", "renderer",
                                              "passes", "reason"], extrasaction="ignore")
                table.writeheader()
                for key, row in rows.items():
                    if row["status"] not in ("not_mob", "no_factory"):
                        table.writerow(dict(id=key, **row))
            if not all("minecraft:" + k in rows for k in ("cow", "skeleton", "ender_dragon")):
                raise ValueError("Incomplete registry")
        else:
            if set(rows) != {HOLDOUT}:
                raise ValueError("Missing frozen model")
            meta["hashes"] = DATA["holdout"]
        (OUT / (label + ".json")).write_text(json.dumps(meta, indent=2))
    return meta


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--hidden", action="store_true", required=True)
    parser.parse_args()
    probe(True)
    probe(False)
