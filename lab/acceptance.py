"""Known-pose offline ray acceptance with a hidden, isolated capture client."""
import argparse
from collections import Counter, defaultdict
import json
import struct
import subprocess
from zipfile import ZipFile

import numpy as np

import capture
from capture import digest_file
from inventory import OUT, verify_holdout
import bench_summary
import motion
from reference import _compare_scan, _posed_triangles
from server_probe import product

VIEWS = ("front", "rear", "right", "left", "top", "bottom")
SHAPE = (41, 81)
POSES = range(40)
ALGORITHMS = ("direct", "bvh")
SOURCE = OUT / "poses"


def evaluate(rows: list[dict]) -> dict:
    """Group before scoring. Each record can describe a single ray or a ready batch."""
    if not rows:
        raise ValueError("No observations")
    groups = defaultdict(list)
    for row in rows:
        groups[row["scene"]].append(row)
    report = {}
    for scene, records in groups.items():
        reasons = Counter()
        expected, observed = [], []
        ages = []
        total, available = 0, 0
        for r in records:
            ref = np.atleast_1d(r["reference"])
            if np.isnan(ref).any() or (ref < 0).any():
                raise ValueError(f"{scene}: invalid reference")
            total += ref.size
            age = None if r.get("frame") is None else r["requested"] - r["frame"]
            if age is not None:
                ages.append(age)
            if r.get("status") != "READY" or age is None:
                reasons["unavailable"] += ref.size
                continue
            if age:
                reasons["stale"] += ref.size
            if r["owners"] != 1:
                reasons["ownership"] += ref.size
            elif age == 0:
                available += ref.size
            actual = np.atleast_1d(r["actual"])
            if ref.shape != actual.shape:
                raise ValueError(f"{scene}: missing data")
            finite = np.isfinite(actual)
            for reason, mask in (("range", actual > r["reach"]), ("occlusion", actual >= r["wall"]),
                                 ("invalid", (actual < 0) | np.isnan(actual))):
                count = int(np.count_nonzero(mask if reason == "invalid" else finite & mask))
                if count:
                    reasons[reason] += count
            expected.append(ref.ravel())
            observed.append(actual.ravel())
        if not total:
            raise ValueError(f"{scene}: no observations")
        ref = np.concatenate(expected or [[]])
        obs = np.concatenate(observed or [[]])
        truth, found = np.isfinite(ref), np.isfinite(obs)
        both = truth & found
        errors = abs(ref[both] - obs[both])
        tp = len(errors)
        precision = tp / int(found.sum()) if found.any() else None
        recall = tp / int(truth.sum()) if truth.any() else None
        p99 = float(np.quantile(errors, .99)) if tp else None
        for key, value in (("precision", precision), ("recall", recall)):
            if value is None or value < .99:
                reasons[key] = "empty" if value is None else "below_99_pct"
        if p99 is None or p99 > .01:
            reasons["distance"] = "empty" if p99 is None else "above_0.01"
        report[scene] = dict(passed=not reasons, reasons=dict(reasons), requested=total,
                             unavailable=total-len(obs), coverage=available/total, age_frames=sorted(set(ages)),
                             tp=tp, fp=int((found & ~truth).sum()), fn=int((truth & ~found).sum()),
                             tn=int((~found & ~truth).sum()), precision=precision, recall=recall, p99_error=p99)
    return report


def view_grid(mesh, view):
    # Fixed world axes. Use the same target centre and field of view across animation.
    axis = np.array([(0,0,1), (0,0,-1), (-1,0,0), (1,0,0), (0,1,0), (0,-1,0)])[view]
    up = np.array([0,1,0]) if view < 4 else np.array([0,0,-axis[1]])
    side = np.cross(up, axis)
    basis = np.stack((side, up, -axis))
    eye = np.array([0, 5, -5]) + axis * 100
    projected = (mesh-eye) @ basis.T
    pixels = projected[..., :2] / projected[..., 2:]
    extent = np.array([.50, .33 if view < 4 else .50])
    if (projected[..., 2] <= 0).any() or (abs(pixels) >= extent).any() or np.linalg.norm(mesh-eye, axis=-1).max() >= 160:
        raise ValueError("Clipped mesh")
    u = np.linspace(-extent[0], extent[0], SHAPE[1])
    v = np.linspace(-extent[1], extent[1], SHAPE[0])
    x, y = np.meshgrid(u, v)
    d = np.column_stack((x.ravel(), y.ravel(), np.ones(x.size))) @ basis
    d /= np.linalg.norm(d, axis=1)[:,None]
    return np.column_stack((np.tile(eye, (len(d),1)), d, np.full(len(d),160.), np.full(len(d),np.inf))), (u, v, pixels)


def projected_reference(mesh, rays, uv):
    # Enumerate only pixels in each projected triangle's bounding rectangle.
    # Test the three oriented edge planes and intersect the triangle plane
    # independently of the product's barycentric solver and acceleration.
    u, v, pixels = uv
    low, high = pixels.min(axis=1)-1e-10, pixels.max(axis=1)+1e-10
    x, y = np.searchsorted(u, low[:,0]), np.searchsorted(v, low[:,1])
    width = np.searchsorted(u, high[:,0])-x
    counts = width * (np.searchsorted(v, high[:,1])-y)
    face = np.repeat(np.arange(len(mesh)), counts)
    offset = np.arange(len(face)) - (np.cumsum(counts)-counts)[face]
    row, col = np.divmod(offset, width[face])
    index = (row + y[face])*len(u) + col + x[face]
    a, b, c = (mesh[face]-rays[0,:3]).transpose(1,0,2)
    d = rays[index,3:6]
    def dot(l, r):
        return np.einsum("ij,ij->i", l, r)
    edges = np.stack([dot(np.cross(p, q), d) for p,q in ((a,b), (b,c), (c,a))])
    inside = (edges >= -1e-10).all(axis=0) | (edges <= 1e-10).all(axis=0)
    normal = np.cross(b-a,c-a)
    with np.errstate(divide="ignore", invalid="ignore"):
        distance = dot(normal,a)/dot(normal,d)
    take = inside & (distance > 0) & (distance <= rays[index,6])
    result = np.full(len(rays), np.inf)
    np.minimum.at(result, index[take], distance[take])
    return result


def query(paths, rays):
    packets = []
    for batch in rays:
        batch = batch.reshape(-1,8)
        packets.extend([struct.pack(">i", len(batch)), batch.astype(">f8").tobytes()])
    cmd = ["java", "-Ddual=true", "-cp", product(), capture.LAB / "fixture/ReplayMotion.java", *paths]
    data = subprocess.run(cmd, input=b"".join(packets), stdout=subprocess.PIPE, check=True).stdout
    return np.frombuffer(data, dtype=">f8").reshape(*rays.shape[:-1], 2)


def map_inputs(root, jar):
    # Frame numbers alone cannot identify frozen poses. Include the aggregate
    # summary consumed by the scanner and the original per-entity recordings.
    poses = root / "poses"
    digest = digest_file(jar)
    names = {p.name for p in poses.iterdir() if p.suffix in (".json", ".tri") and p.name != "capture.json"}
    hashes = capture.verify_recording(poses, names, digest)
    if names != set(hashes):
        raise ValueError("Incomplete pose capture provenance")
    return dict(product_sha256=digest, mesh_sha256=capture.DATA["mesh"]["sha256"], pose_files_sha256=hashes)


def seal_maps(root, jar, inputs):
    if inputs != map_inputs(root, jar):
        raise ValueError("Inputs changed during ray replay")
    manifest = dict(inputs, maps_sha256=digest_file(root / "maps.npz"))
    temp = root / "maps.json.tmp"
    temp.write_text(json.dumps(manifest, indent=2))
    temp.replace(root / "maps.json")


def verify_maps(root, jar):
    manifest = json.loads((root / "maps.json").read_bytes())
    current = dict(map_inputs(root, jar), maps_sha256=digest_file(root / "maps.npz"))
    if manifest != current:
        raise ValueError("Map provenance mismatch: JAR, capture, mesh or maps differ")
    return manifest


def grid_scan(meta):
    inputs = map_inputs(OUT, product())
    if meta != json.loads((SOURCE / "results.json").read_bytes()):
        raise ValueError("Pose metadata differs from saved capture")
    paths, rays, truth = [], [], []
    for i in POSES:
        label = f"pose-{i}"
        p = meta[label]
        if p["invalid"] or p["ambiguous"] or p["a"] != i or p["faces"] != 10328:
            raise ValueError(f"Bad capture: {label}")
        paths.append(SOURCE / (label + ".tri"))
        pose = [p[k] for k in ("a","b","blend","scale","yaw","roll","jaw","stretch")]
        mesh = _posed_triangles(capture.MESH, pose + [0]*6)
        grids = [view_grid(mesh, view) for view in range(6)]
        rays.append([r for r, _ in grids])
        truth.append([projected_reference(mesh, r, uv) for r, uv in grids])
    rays = np.array(rays).reshape(40,6,*SHAPE,8)
    truth = np.array(truth).reshape(40,6,*SHAPE)
    print("Replaying", truth.size, "rays per algorithm", flush=True)
    actual = query(paths, rays)
    np.savez_compressed(OUT / "maps.npz", views=VIEWS, rays=rays, reference=truth,
                        direct=actual[...,0], bvh=actual[...,1],
                        frames=[meta[f"pose-{i}"]["frame"] for i in POSES])
    seal_maps(OUT, product(), inputs)
    return rays, truth, actual


def box_reference(boxes, rays):
    nearest = np.full(len(rays), np.inf)
    for box in boxes:
        matrix = np.array(box["transform"]).reshape(4,4).T
        inverse = np.linalg.inv(matrix[:3,:3]).T
        origin = (rays[:,:3]-matrix[:3,3]) @ inverse
        d = rays[:,3:6] @ inverse
        with np.errstate(divide="ignore"):
            a = (np.array(box["min"])/16-origin)/d
            b = (np.array(box["max"])/16-origin)/d
        start = np.minimum(a,b).max(axis=1)
        end = np.maximum(a,b).min(axis=1)
        valid = (start <= end) & (start >= 0) & (start <= rays[:,6])
        nearest[valid] = np.minimum(nearest[valid], start[valid])
    return nearest


def row(scene, meta, rays, truth, distances):
    frame = meta["frame"]
    return dict(scene=scene, requested=frame, frame=frame, owners=1,
                status="INVALID" if meta["ambiguous"] or meta["invalid"] else "READY",
                reference=truth, actual=distances, reach=rays[...,6], wall=rays[...,7])


def controls(meta):
    rows = []
    x, y = np.meshgrid(np.linspace(-.9,.9,81), np.linspace(-1.3,1.3,41))
    # Keep the original tangent-aligned sample. Additional cow grid probes
    # sensitivity to shifting the horizontal sampling by half a cell.
    for name, shift in (("cow", 0), ("skeleton", 0), ("cow", .9/80)):
        label = name + ("-shifted" if shift else "")
        d = np.column_stack((x.ravel()+shift, y.ravel(), np.full(x.size,-3.)))
        d /= np.linalg.norm(d, axis=1)[:,None]
        rays = np.column_stack((np.tile([0,1,3],(len(d),1)), d, np.full(len(d),5.), np.full(len(d),np.inf)))
        boxes = meta[name]["boxes"]
        if len(boxes) != (9 if name == "cow" else 7):
            raise ValueError(f"{name}: missing reference boxes")
        truth = box_reference(boxes, rays)
        observed = query([SOURCE / (name+".tri")], rays[None])[0]
        np.savez(OUT / (label+".npz"), rays=rays, reference=truth,
                 direct=observed[:,0], bvh=observed[:,1])
        for i, method in enumerate(ALGORITHMS):
            rows.append(row(f"{label}/{method}", meta[name], rays, truth, observed[:,i]))

    # Triangle two blocks from the eye. Walls ahead, tied and behind,
    # then reach equal to, just short of and beyond the target.
    mesh = OUT / "obstacle.tri"
    mesh.write_bytes(struct.pack(">9d", -1, -1, 2, 1, -1, 2, 0, 1, 2))
    rays = np.array([[0,0,0,0,0,1,r,w] for w in (1,2,3,np.inf) for r in (1.999,2.,3.)])
    truth = np.where((rays[:,6] >= 2.) & (rays[:,7] > 2.), 2., np.inf)
    observed = query([mesh], rays[None])[0]
    np.savez(OUT / "obstacle.npz", rays=rays, reference=truth, direct=observed[:,0], bvh=observed[:,1])
    for i, method in enumerate(ALGORITHMS):
        static = dict(frame=0, ambiguous=False, invalid=False)
        rows.append(row("obstacle/"+method, static, rays, truth, observed[:,i]))
    return evaluate(rows)


def dynamic(digest):
    motion.OUTPUT = OUT / "motion"
    results = motion.replay(motion.CASES, digest)
    rows = []
    for case, record in results.items():
        with np.load(motion.OUTPUT / (case+".npz")) as batch:
            for stage in ("atPick", "prediction", "atEnd"):
                state = record[stage]
                for label, selection in (("live", slice(0,1)), ("grid", slice(1,None))):
                    rays = batch["rays"][selection]
                    rows.append(dict(scene=f"{case}/{stage}/{label}", owners=1, requested=record["requested"],
                                     frame=state["available"], status=state["status"], reference=batch["reference"][selection],
                                     actual=batch[stage][selection] if stage in batch else None,
                                     reach=rays[:,6], wall=rays[:,7]))
    return evaluate(rows)


def read_inventory(root, name, digest):
    meta = json.loads((root / (name + ".json")).read_bytes())
    if meta.get("product_sha256") != digest:
        raise ValueError(f"{name}: unverified inventory provenance or JAR mismatch")
    return meta


def publish(meta, rays, truth, actual):
    capture.verify()
    verify_holdout()
    provenance = verify_maps(OUT, product())
    digest = provenance["product_sha256"]
    motion.verify_capture(OUT / "motion", motion.CASES, digest)
    vanilla = read_inventory(OUT, "vanilla", digest)
    heldout = read_inventory(OUT, "holdout", digest)
    if heldout["hashes"] != capture.DATA["holdout"] or vanilla["mods"] != ["fixture.jar", "perfecthitbox.jar"]:
        raise ValueError("Unexpected inventory profile")
    if truth.shape != (40,6,41,81) or actual.shape != (*truth.shape,2) or rays.shape != (*truth.shape,8):
        raise ValueError("Incomplete grid")
    rows = []
    for i in POSES:
        info = meta[f"pose-{i}"]
        for j, view in enumerate(VIEWS):
            for k, method in enumerate(ALGORITHMS):
                for scene in (method, f"{method}/{view}", f"{method}/{view}/{i}"):
                    rows.append(row(scene, info, rays[i,j], truth[i,j], actual[i,j,...,k]))
    grids = evaluate(rows)
    with (OUT / "maps.txt").open("w") as maps:
        maps.write("# hit  . miss  + false positive  - false negative\n")
        for i in POSES:
            for j, view in enumerate(VIEWS):
                reference = np.isfinite(truth[i,j])
                for k, method in enumerate(ALGORITHMS):
                    observed = np.isfinite(actual[i,j,...,k])
                    chars = np.where(reference, np.where(observed, "#", "-"), np.where(observed, "+", "."))
                    maps.write(f"\n{method} pose {i} {view}\n")
                    maps.writelines("".join(line)+"\n" for line in chars[::-1])
    with ZipFile(capture.ARCHIVE) as history:
        historical = [_compare_scan(capture.MESH, history, scan) for scan in capture.DATA["scans"]]
    costs = bench_summary.summarize()
    if digest != costs["product_sha256"]:
        raise ValueError("JAR differs from the measured build")
    result = dict(product_sha256=digest, maps_sha256=provenance["maps_sha256"],
                  grids=grids, controls=controls(meta), historical=historical,
                  motion=dynamic(digest), costs=costs, holdout_exploratory=heldout["types"],
                  inventory=Counter(item["status"] for item in vanilla["types"].values()))
    (OUT / "results.json").write_text(json.dumps(result, indent=2, allow_nan=False))
    for label in ALGORITHMS:
        print(label, grids[label])
    print("controls", result["controls"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--hidden", action="store_true")
    group.add_argument("--report", action="store_true", help="Rescore existing captures and maps without launching")
    parser.add_argument("--poses", type=int, required=True, choices=[40])
    parser.add_argument("--views", type=int, required=True, choices=[6])
    parser.add_argument("--grid", required=True, choices=["81x41"])
    args = parser.parse_args()
    if args.hidden:
        capture.EVIDENCE = SOURCE
        expected = digest_file(product())
        meta = capture.capture(POSES)
        if digest_file(product()) != expected:
            raise ValueError("JAR changed during capture")
        publish(meta, *grid_scan(meta))
    else:
        verify_maps(OUT, product())
        meta = json.loads((SOURCE / "results.json").read_bytes())
        with np.load(OUT / "maps.npz") as maps:
            if list(maps["frames"]) != [meta[f"pose-{i}"]["frame"] for i in POSES]:
                raise ValueError("Mismatched frames")
            publish(meta, maps["rays"], maps["reference"], np.stack([maps[m] for m in ALGORITHMS], axis=-1))
