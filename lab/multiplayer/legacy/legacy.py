"""Replay the historical 91-type dedicated-server grid using the public multiplayer launcher."""
import argparse
import csv
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sys
import tempfile
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
SOURCE = HERE / "ServerLab.java"
EXPECTED = json.loads((HERE / "inputs.json").read_bytes())


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def digest(value):
    text = json.dumps(value, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(text.encode()).hexdigest()


def save(path, value):
    path.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def inputs(a):
    a.jar = a.jar.resolve(strict=True)
    require(a.jar.suffix.lower() == ".jar" and a.jar.name.lower() not in
            {name.lower() for name in EXPECTED["mods"]} | {"phlab.jar"}, "Invalid product filename")
    with ZipFile(a.jar) as jar:
        require({"perfecthitbox/Melee.class", "perfecthitbox/PoseSync.class"} <= set(jar.namelist()),
                "Expected a complete Perfect Hitbox JAR")
    a.deps = []
    for folder in a.mods:
        require(folder.is_dir(), f"No such mod directory: {folder}")
    for name, expected in EXPECTED["mods"].items():
        files = [(folder / name).resolve() for folder in a.mods if (folder / name).is_file()]
        require(len(files) == 1 and sha(files[0]) == expected, "Missing, duplicate or changed JAR: " + name)
        a.deps.append(files[0])

    cache = {p.relative_to(a.cache).as_posix(): sha(p) for p in a.cache.rglob("*.ph")}
    require(digest(cache) == EXPECTED["cache"], "Expected the original poses-v6 cache and poses-v5 variants")
    lines = a.rays.read_text(encoding="utf-8-sig").splitlines()
    require(hashlib.sha256("\n".join(lines).encode()).hexdigest() == EXPECTED["rays"],
            "The historical rays differ")
    masks = {}
    for line in lines:
        name, *poses = line.split(" ")
        require(len(poses) == 6 and all(re.fullmatch("[01]{121}", m) for m in poses), "Bad rays: " + name)
        masks[name] = poses
    require(len(masks) == len(lines) == 91, "Expected 91 distinct entity types")
    return cache, lines, masks


def read_grid(path, masks):
    with path.open(encoding="utf-8-sig", newline="") as stream:
        rows = list(csv.DictReader(stream))
    require(len(rows) == 637, "Expected exactly 637 grid rows")
    for i, (name, poses) in enumerate(masks.items()):
        for j, pose in enumerate((1, 2, 3, 4, 5, 0, 0)):
            row = rows[i * 7 + j]
            require(row["id"] == name and row["pose"] == str(pose), f"Unexpected row {i * 7 + j}")
            require(int(row.pop("query_ns")) >= 0, "Invalid timing")
            bits = row["total_mask"]
            if j == 6:
                require(bits == "" and row["aim"] == "gap", "Missing gap trial: " + name)
                continue
            require(re.fullmatch("[01]{121}", bits), "Incomplete mask: " + name)
            samples = [x + y for x, y in zip(poses[pose], bits, strict=True)]
            for key, pair in zip(("tp", "tn", "fp", "fn"), ("11", "00", "01", "10")):
                require(int(row[key]) == samples.count(pair), f"Inconsistent {key}: {name} pose {pose}")
    return rows


def fixture(launch, p, log, output, hidden, empty_structure):
    classes = p / "classes"
    classes.mkdir()
    args = p / "compile.args"
    cp = os.pathsep.join(path.as_posix() for path in launch.cp)
    args.write_text('-proc:none -encoding UTF-8 -cp "' + cp + '"', encoding="utf-8")
    hidden([str(launch.javac), "-J-Dfile.encoding=UTF-8", "@" + str(args), "-d", str(classes),
            str(SOURCE)], p, log, seconds=90)
    with ZipFile(output, "w") as jar:
        jar.writestr("META-INF/neoforge.mods.toml",
                     'modLoader="javafml"\nloaderVersion="[4,)"\nlicense="Private"\n'
                     '[[mods]]\nmodId="phlab"\nversion="1.0"\ndisplayName="Lab"\n')
        for file in sorted(classes.rglob("*.class")):
            jar.write(file, file.relative_to(classes))
        jar.writestr("data/phlab/structure/empty.nbt", empty_structure())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--hidden", required=True, action="store_true")
    parser.add_argument("--check", action="store_true", help="Validate inputs without compiling or starting Java")
    for key in ("jar", "cache", "rays", "launch"):
        parser.add_argument("--" + key, required=True, type=Path)
    parser.add_argument("--mods", type=Path, action="append", required=True, help="Repeat for additional folders")
    parser.add_argument("--runtime-log", type=Path)
    parser.add_argument("--lab", type=Path, default=HERE.parent, help="Directory containing launch.py and hidden.py")
    parser.add_argument("--reference", type=Path, help="Optional original alpha.7 grid for row-level differences")
    parser.add_argument("--out", type=Path)
    a = parser.parse_args()
    if not a.check and (not a.out or a.out.exists()):
        parser.error("Choose a new --out directory")
    sys.path.insert(0, str(a.lab.resolve(strict=True)))
    from hidden import hidden
    from launch import Launch, empty_structure

    cache, lines, masks = inputs(a)
    launch = Launch(a)
    reference = read_grid(a.reference, masks) if a.reference else None
    if reference:
        require(digest(reference) == EXPECTED["alpha7"], "Reference differs from alpha.7")
    product = sha(a.jar)
    print(product, len(a.deps), "mods,", len(cache), "cache files,", len(masks), "types", flush=True)
    if a.check:
        return
    a.out.mkdir(parents=True, exist_ok=False)
    save(a.out / "setup.json", dict(product=a.jar.name, sha=product, profiles=cache,
                                   rays=EXPECTED["rays"], fixture=sha(SOURCE), reference=EXPECTED["alpha7"]))
    with tempfile.TemporaryDirectory() as tmp:
        p = Path(tmp)
        game = p / "game"
        mods = game / "mods"
        mods.mkdir(parents=True)
        for file in [a.jar, *a.deps]:
            shutil.copyfile(file, mods / file.name)
        fixture(launch, p, a.out / "javac.log", mods / "phlab.jar", hidden, empty_structure)
        hashes = {f.name: sha(f) for f in mods.glob("*.jar")}
        require(hashes == EXPECTED["mods"] | {a.jar.name: product, "phlab.jar": hashes["phlab.jar"]},
                "Game JARs changed during preparation")
        save(a.out / "mods.json", hashes)
        for name, expected in cache.items():
            dest = game / "config/perfecthitbox" / name
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(a.cache / name, dest)
            require(sha(dest) == expected, "Cache changed during preparation")
        (game / "rays.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
        (game / "server.properties").write_text("server-ip=127.0.0.1\nserver-port=0\n", encoding="ascii")
        cmd = launch.command(p, {"neoforge.gameTestServer": "true", "neoforge.enabledGameTestNamespaces": "phlab"},
                             server=True)
        log = a.out / "server.log"
        try:
            hidden(cmd, game, log, seconds=180)
        finally:
            for name in ("grid.csv", "server-timing.csv"):
                if (game / name).is_file():
                    shutil.copyfile(game / name, a.out / name)
        text = log.read_text(encoding="utf-8", errors="replace")
        require("restored 250 automatic profiles" in text, "Missing historical profiles")
        require("All 1 required tests passed" in text, "GameTest did not pass")
    rows = read_grid(a.out / "grid.csv", masks)
    actual = digest(rows)
    result = dict(types=len(masks), rows=len(rows), rays=91 * 6 * 121, gridSha256=actual,
                  matchesAlpha7=actual == EXPECTED["alpha7"])
    if reference:
        result["changedRows"] = [i for i, row in enumerate(rows) if row != reference[i]]
    save(a.out / "summary.json", result)
    print(result)
    require(result["matchesAlpha7"], "Grid differs from alpha.7, excluding query_ns")


if __name__ == "__main__":
    main()
