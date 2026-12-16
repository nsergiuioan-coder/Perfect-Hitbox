"""Offline T3/T4 replay or matched fresh NeoForge launches on a private Windows desktop."""
from argparse import ArgumentParser
import csv
from hashlib import sha256
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time

import numpy as np

from capture import ROOT, LAB, DATA, PROFILE, WORK, command, prepare, verify
from hidden import hidden

BASE = ROOT / "build/evidence"
OUT = BASE / "bench"
CORE = ROOT / "core/build/classes/java/main"


def digest(path):
    return sha256(path.read_bytes()).hexdigest()


def dump(path, value):
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(value, indent=2, allow_nan=False))
    tmp.replace(path)


def replay(seed):
    capture = BASE / "capture"
    motion = BASE / "motion"
    direction = np.array([43, -15.62, -34])
    boss = [-43, 21.62, 34, *(direction / np.linalg.norm(direction)), 5]
    rows = [("boss", capture / f"pose-{p}.tri", *boss) for p in range(40)]
    for case in ("wing", "bite", "roll", "scale", "teleport", "reload"):
        for when in ("before", "after"):
            label = f"{case}-{when}"
            meta = json.loads((motion / f"{label}.json").read_bytes())
            ray = meta["ray"]
            for i in range(2):
                path = motion / f"{label}-{i}.tri"
                uuid = json.loads(path.with_suffix(".json").read_bytes())["uuid"]
                target, = [c["atEnd"] for c in meta["candidates"] if c["entity"] == uuid]
                origin = [ray["origin"][k]-target["origin"][k] for k in "xyz"]
                rows.append((f"motion{i}", path, *origin, *(ray["unitDirection"][k] for k in "xyz"), ray["reach"]))
    for label in ("cow", "skeleton"):
        rows.append((label, capture / f"{label}.tri", 0, 0.9, 3, 0, 0, -1, 5))
    out = OUT / f"replay-{seed}"
    out.mkdir(exist_ok=True, parents=True)
    inputs, raw = out / "inputs.csv", out / "trials.csv"
    # Relative paths keep input transport independent of the checkout path.
    inputs.write_text("".join(",".join(map(str, (group, path.relative_to(ROOT).as_posix(), *ray)))+"\n"
                              for group, path, *ray in rows))
    subprocess.run(["javac", "-cp", CORE, "-d", out, LAB / "fixture/ReplayBench.java"], check=True)
    subprocess.run(["java", "-Xmx1g", "-cp", os.pathsep.join(map(str, [CORE, out])),
                    "ReplayBench", inputs, raw, str(seed)], cwd=ROOT, check=True)
    with raw.open() as f:
        trials = list(csv.DictReader(f))
    if len(trials) != (len(rows)+40)*64*2:
        raise ValueError("Incomplete replay")
    result = {}
    for family in ("boss", "motion", "controls", "extended", "ordinary"):
        result[family] = {}
        for algorithm in ("direct", "bvh"):
            data = []
            for t in trials:
                name = t["mesh"]
                group = ("extended" if t["extended"] == "true" else "boss" if name.startswith("pose-")
                         else "motion" if "-before-" in name or "-after-" in name else "controls")
                if t["search"] == algorithm and (group == family or family == "ordinary" and group != "extended"):
                    data.append([int(t[k]) for k in ("assemble_ns", "update_ns", "query_ns", "assemble_bytes",
                                                     "search_bytes")] + [int(t["hit"] == "true")])
            arr = np.asarray(data)
            total = arr[:, :3].sum(axis=1)
            result[family][algorithm] = dict(n=len(data), hits=int(arr[:, 5].sum()), mean_ns=total.mean(),
                median_ns=np.median(total), mean_assembly_ns=arr[:, 0].mean(), mean_update_ns=arr[:, 1].mean(),
                mean_query_ns=arr[:, 2].mean(), mean_bytes=arr[:, 3:5].sum(axis=1).mean())
    print(json.dumps(result, indent=2))
    dump(out / "results.json", dict(seed=seed, divergences=0, results=result, raw_sha256=digest(raw),
         inputs={path.name: digest(path) for _, path, *_ in rows}))


def manifest(args):
    verify()
    jar, = (ROOT / "mod/build/libs").glob("perfecthitbox-*.jar")
    launch = command({})
    files = [LAB / n for n in ("bench.py", "hidden.py", "capture.py", "fixture/Timing.java")]
    return dict(seed=424242, loader="Minecraft 1.21.1 / NeoForge 21.1.268", warmup=args.warmup,
                seconds=args.seconds, product_sha256=digest(jar), mesh_sha256=DATA["mesh"]["sha256"],
                mods=PROFILE["files"], sources={p.name: digest(p) for p in files},
                runtime_sha256=digest(Path(launch[0])),
                launch_sha256=sha256(json.dumps(launch).encode()).hexdigest(),
                arguments={Path(p[1:]).name: digest(Path(p[1:])) for p in launch if p.startswith("@")},
                jvm=launch[1:5], dimensions=[1280,720], index="direct", reach="native")


def load_trace(folder, scene, product, config):
    info = json.loads((folder / "run.json").read_bytes())
    # Missing fields on A are deliberately blank, never zero.
    frames = np.genfromtxt(folder / "frames.csv", delimiter=",", names=True, ndmin=1)
    ticks = np.genfromtxt(folder / "ticks.csv", delimiter=",", names=True, ndmin=1)
    elapsed, costs = frames["elapsed_ns"], frames["frame_ns"]
    count = 1 if scene=="boss" else int(scene)
    duration = config["seconds"]*10**9
    if (info["scene"] != scene or info["product"] != product or info["count"] != count
            or info["warmup_ns"] < config["warmup"]*10**9 or len(frames) != info["frames"]
            or len(ticks) != info["ticks"] or not len(ticks) or not len(frames)
            or elapsed[-1] < duration or elapsed[-1]-costs[-1] >= duration
            or (costs <= 0).any() or not np.array_equal(costs.cumsum(), elapsed)
            or not (np.diff(ticks["elapsed_ns"])>0).all() or not (ticks["tick_ns"]>0).all()
            or not (frames["heap_bytes"]>0).all() or not (np.diff(frames["tick"])>=0).all()
            or not all(info[k]>0 for k in ("render_alloc_bytes", "thread_cpu_ns", "process_cpu_ns"))
            or not (folder / "scene.png").stat().st_size):
        raise ValueError(f"{folder} incomplete run")
    if product:
        if (not all(np.isfinite(frames[k]).all() for k in frames.dtype.names)
                or not (np.diff(frames["frame_id"])==1).all()
                or not all(((frames[k]>=0) & (frames[k]<=count)).all()
                           for k in ("ready_end", "ready_pick", "ready_previous", "hits_end"))
                or info["reach"]!=5):
            raise ValueError(f"{folder} bad diagnostics")
    seconds = elapsed[-1]/1e9
    result = dict(frames=len(frames), seconds=seconds, fps=len(frames)/seconds, ticks=len(ticks),
                  tps=len(ticks)/config["seconds"], tick_mean_ms=ticks["tick_ns"].mean()/1e6,
                  tick_p95_ms=np.percentile(ticks["tick_ns"],95)/1e6,
                  render_alloc_bytes=info["render_alloc_bytes"]/len(frames),
                  render_cpu_ms=info["thread_cpu_ns"]/len(frames)/1e6,
                  process_cpu_ms=info["process_cpu_ns"]/len(frames)/1e6,
                  mean_heap_mib=frames["heap_bytes"].mean()/2**20, peak_heap_mib=frames["heap_bytes"].max()/2**20)
    for p in (50,95,99):
        result[f"frame_p{p}_ms"] = np.percentile(costs,p)/1e6
    for i, n in enumerate(np.histogram(elapsed, bins=np.linspace(0,duration,4))[0]):
        result[f"fps_third_{i+1}"] = n*3/config["seconds"]
    if product:
        for k in ("render_capture_ns", "update_ns", "pick_ns", "end_ns"):
            result[k] = frames[k].mean()
        for k in ("ready_pick", "ready_previous", "ready_end"):
            result[k] = frames[k].mean()/count
        result.update(native_reach=info["reach"], hits_end=int(frames["hits_end"].sum()),
                      fallback_pick=1-result["ready_pick"], fallback_end=1-result["ready_end"])
    return result


def launch(folder, scene, product, config):
    folder.mkdir()
    with tempfile.TemporaryDirectory(dir=ROOT / "build") as tmp:
        game = prepare(Path(tmp), "Timing.java", product)
        jar = game / "mods/perfecthitbox.jar"
        if jar.exists()!=product or product and digest(jar)!=config["product_sha256"]:
            raise ValueError("Unexpected product version")
        options = game / "options.txt"
        # Include distant small models such as chickens in every scene.
        options.write_text(options.read_text().replace("entityDistanceScaling:1.0", "entityDistanceScaling:5.0"))
        shutil.copyfile(options, folder / "options.txt")
        classes = Path(tmp)/"fixture"
        dump(folder / "fixture.json", {p.name: digest(p) for p in classes.rglob("*.class")})
        props = dict(observe=str(product).lower(), warm=config["warmup"], seconds=config["seconds"], scene=scene)
        try:
            hidden(command(props), game, folder / "client.log", seconds=180+config["warmup"]+config["seconds"])
        finally:
            verify()
        for name in ("run.json", "frames.csv", "ticks.csv", "screenshots/scene.png"):
            shutil.copy(game / name, folder)
    return load_trace(folder, scene, product, config)


def pair_files(pair):
    return {p.relative_to(pair).as_posix():digest(p) for leg in ("A","B") for p in (pair/leg).iterdir()}


def validate_pair(folder):
    a,b = (json.loads((folder/leg/"run.json").read_bytes()) for leg in "AB")
    keys = "scene count camera target aim eye gpu driver java cpu ram entity_distance render_distance simulation_distance graphics fov"
    for key in keys.split():
        if a[key]!=b[key]:
            raise ValueError(f"Unmatched {key}")
    for name in ("fixture.json", "options.txt"):
        if (folder/"A"/name).read_bytes() != (folder/"B"/name).read_bytes():
            raise ValueError(f"Unmatched {name}")


def measure_pair(root, scene, number, args, config):
    order = "AB" if number%2 else "BA"
    target = root / f"pair-{number:02}"
    if target.exists():
        saved = json.loads((target/"pair.json").read_bytes())
        if saved["order"]!=order or saved["files"]!=pair_files(target) or saved["config"]!=config:
            raise ValueError(f"Changed pair {target}")
        return saved
    for retry in range(3):
        work = Path(tempfile.mkdtemp(dir=root, prefix=f"attempt-{number:02}-"))
        result = dict(pair=number, order=order, config=config)
        try:
            for leg in order:
                if manifest(args)!=config:
                    raise ValueError("Version changed")
                result[leg] = launch(work/leg, scene, leg=="B", config)
                print(scene, number, leg, result[leg], flush=True)
            validate_pair(work)
            result["fps_loss_pct"] = 100*(1-result["B"]["fps"]/result["A"]["fps"])
            result["p99_increase_pct"] = 100*(result["B"]["frame_p99_ms"]/result["A"]["frame_p99_ms"]-1)
            result["files"] = pair_files(work)
            dump(work/"pair.json", result)
            work.rename(target)
            return result
        except Exception as error:
            print("Discarding both legs", work, error, flush=True)
            (work/"invalid.txt").write_text(repr(error))
            if retry==2 or manifest(args)!=config:
                raise
            time.sleep(2)


def crossing(values):
    # Predeclared +-2 percentage points around the 5% threshold.
    return min(values)<5<=max(values) and abs(np.median(values)-5)<=2


def suite(args):
    if args.seed!=424242 or min(args.warmup,args.seconds,args.pairs)<1 or args.seconds>60:
        raise ValueError("Use seed 424242 and positive durations up to 60 seconds of acquisition")
    scenes = args.scenes.split(",")
    if not set(scenes) <= {"boss","32","100","300"}:
        raise ValueError("Unknown scene")
    config = manifest(args)
    standard = (args.pairs, args.warmup, args.seconds)==(5,15,60)
    root = OUT / ("full" if standard else f"pilot-{args.pairs}-{args.warmup}-{args.seconds}")
    root.mkdir(exist_ok=True, parents=True)
    metadata = root/"manifest.json"
    if metadata.exists() and json.loads(metadata.read_bytes())!=config:
        raise ValueError(f"{root} belongs to a different build or harness")
    dump(metadata,config)
    for scene in scenes:
        folder = root/scene
        folder.mkdir(exist_ok=True)
        pairs = []
        limit = args.pairs
        while len(pairs)<limit:
            pairs.append(measure_pair(folder,scene,len(pairs)+1,args,config))
            losses = [p["fps_loss_pct"] for p in pairs]
            tails = [p["p99_increase_pct"] for p in pairs]
            if standard and len(pairs)==5 and crossing(losses):
                limit=10
            summary = dict(scene=scene, complete=len(pairs)==limit, required=limit, fps_loss_pct=losses,
                           median_loss_pct=np.median(losses), p99_increase_pct=tails,
                           median_p99_increase_pct=np.median(tails),
                           ambiguous=len(pairs)>=10 and bool(crossing(losses)),
                           full_coverage=all(p["B"]["ready_end"]==1 for p in pairs))
            for leg in "AB":
                summary[leg] = {k:np.median([p[leg][k] for p in pairs]) for k in pairs[0][leg]}
            print(scene, losses, tails, flush=True)
            dump(folder/"summary.json",summary)


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--replay", action="store_true")
    modes.add_argument("--hidden", action="store_true")
    parser.add_argument("--seed", type=int, default=424242)
    parser.add_argument("--scenes", default="boss,32,100")
    parser.add_argument("--warmup", type=int, default=15)
    parser.add_argument("--seconds", type=int, default=60)
    parser.add_argument("--pairs", type=int, default=5)
    args = parser.parse_args()
    if args.replay:
        replay(args.seed)
    else:
        suite(args)
