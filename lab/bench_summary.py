"""Verify retained pairs and index the revised 5/1/1/1 measurement without changing raw data."""
import json
from statistics import median

from bench import LAB, OUT, digest, dump, load_trace, pair_files, validate_pair

ARCHIVE = LAB / "archive/a4816f0/bench.py.txt"
ORIGINAL_SHA256 = "1b06afb5a23d3da836f6a320fe41ad5a6d96d2f8e7aa89a6fecb0a4c4fec4363"


def verify_runner(expected):
    source = ARCHIVE if expected == ORIGINAL_SHA256 else LAB / "bench.py"
    if not source.is_file() or digest(source) != expected:
        raise ValueError(f"Acquisition runner mismatch: {source}")


def read(path):
    return json.loads(path.read_bytes())


def summarize(root=OUT):
    manifest = read(root / "full/manifest.json")
    if (manifest != read(root / "pilot-1-15-60/manifest.json") or manifest["seconds"] != 60
            or manifest["warmup"] != 15 or manifest["seed"] != 424242):
        raise ValueError("Mixed versions or settings")
    verify_runner(manifest["sources"]["bench.py"])
    results = {}
    # The original run was shortened immediately after pair 1 of scene 32.
    # A fresh execution of the revised commands puts all animals in one directory.
    path32 = "full" if (root/"full/32/summary.json").exists() else "pilot-1-15-60"
    for scene, path, required in [("boss", "full", 5), ("32", path32, 1),
                                  ("100", "pilot-1-15-60", 1), ("300", "pilot-1-15-60", 1)]:
        folder = root / path / scene
        summary = read(folder / "summary.json")
        pairs = []
        for i, sub in enumerate(sorted(folder.glob("pair-*")), 1):
            pair = read(sub / "pair.json")
            validate_pair(sub)
            if (pair["config"] != manifest or pair["files"] != pair_files(sub)
                    or pair["pair"] != i or pair["order"] != ("AB" if i%2 else "BA")):
                raise ValueError(f"{sub} provenance mismatch")
            for leg in "AB":
                actual = load_trace(sub / leg, scene, leg=="B", manifest)
                if pair[leg] != actual:
                    raise ValueError(f"{sub}/{leg} raw trace mismatch")
            pairs.append(pair)
        if len(pairs) != required:
            raise ValueError(f"Expected {required} pairs for {scene}")
        losses = [100*(1-p["B"]["fps"]/p["A"]["fps"]) for p in pairs]
        tails = [100*(p["B"]["frame_p99_ms"]/p["A"]["frame_p99_ms"]-1) for p in pairs]
        if losses != summary["fps_loss_pct"] or tails != summary["p99_increase_pct"]:
            raise ValueError(f"{scene} summary mismatch")
        b = [p["B"] for p in pairs]
        n = 1 if scene=="boss" else int(scene)
        opportunities = sum(r["frames"]*n for r in b)
        results[scene] = dict(
            source=(folder/"summary.json").relative_to(root).as_posix(), original_complete=summary["complete"],
            revised_required=required, valid_pairs=len(pairs), revised_complete=True,
            descriptive_only=required==1, fps_loss_pct=losses, p99_increase_pct=tails,
            median_loss_pct=median(losses), median_p99_increase_pct=median(tails),
            control_frames=sum(p["A"]["frames"] for p in pairs), product_frames=opportunities//n,
            hits_end=sum(r["hits_end"] for r in b), entity_frames=opportunities,
            **{k:sum(round(r[k]*n*r["frames"]) for r in b)
               for k in ("ready_end","ready_pick","ready_previous")},
            **{leg:{k:median(p[leg][k] for p in pairs) for k in pairs[0][leg]} for leg in "AB"})
    return dict(product_sha256=manifest["product_sha256"], mesh_sha256=manifest["mesh_sha256"],
                loader=manifest["loader"], seconds=60, warmup=15, seed=424242, scenes=results)


if __name__ == "__main__":
    dump(OUT / "summary.json",summarize())
