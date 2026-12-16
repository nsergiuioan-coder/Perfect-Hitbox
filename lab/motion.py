"""Check actual pick order, replay motion against an independent surface and compare latency."""

from argparse import ArgumentParser
import json
from pathlib import Path
import struct
import subprocess
import tempfile

import numpy as np

from capture import MESH, ROOT, command, compare, digest_file, prepare, save_recording, verify, verify_recording
from hidden import hidden
from reference import _nearest_distances, _posed_triangles
from server_probe import product

OUTPUT = ROOT / "build/evidence/motion"
CASES = ("wing", "bite", "roll", "scale", "teleport", "reload")


def recording_files(cases):
    return [f"{case}-{stage}{suffix}" for case in cases for stage in ("before", "after")
            for suffix in (".json", "-0.json", "-1.json", "-0.tri", "-1.tri")]


def verify_capture(root, cases, digest):
    verify_recording(root, recording_files(cases), digest)


def capture(cases):
    OUTPUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT / "build") as tmp:
        game = prepare(Path(tmp), "Scene.java")
        jar = game / "mods/perfecthitbox.jar"
        digest = digest_file(jar)
        try:
            hidden(command({"motion": ",".join(cases)}), game, OUTPUT / "client.log")
        finally:
            verify()
        if digest_file(jar) != digest:
            raise ValueError("JAR changed during motion capture")
        save_recording(game, OUTPUT, recording_files(cases), digest)


def metrics(expected, actual):
    if actual is None:
        return {"unavailable": len(expected)}
    positive, found = np.isfinite(expected), np.isfinite(actual)
    both = positive & found
    errors = abs(expected[both] - actual[both])
    return dict(tp=int(both.sum()), fp=int((found & ~positive).sum()), fn=int((positive & ~found).sum()),
                tn=int((~found & ~positive).sum()),
                p99_error=float(np.quantile(errors, .99)) if len(errors) else None)


def check_order(case, previous, current, prediction):
    if previous["entity"] != current["entity"] or previous["worldEpoch"] != current["worldEpoch"]:
        raise ValueError(f"{case}: identity change")
    reload = case == "reload"
    if reload:
        if current["resourceEpoch"] <= previous["resourceEpoch"] or current["frame"] <= previous["frame"]:
            raise ValueError("Resource reload not observed")
    elif previous["resourceEpoch"] != current["resourceEpoch"] or current["frame"] != previous["frame"] + 1:
        raise ValueError(f"{case}: frames are not consecutive")
    if case in ("scale", "teleport", "reload"):
        if prediction["status"] == "READY" or "key" in prediction or "hit" in prediction:
            raise ValueError(f"{case}: stale pose after invalidation")
    elif prediction["status"] == "READY" and prediction["key"] != previous:
        raise ValueError(f"{case}: prediction used a different pose")


def vec(item):
    return np.array([item[k] for k in "xyz"])


def fixture_origin(stem, index, measured):
    # Independent world coordinates commanded by MotionScene.prepare, including
    # the stationary second entity. Allow only camera transform roundoff.
    x = 12 if index else (-14 if stem == "teleport-after" else 0)
    expected = np.array([x, 83, 0], dtype=float)
    if not np.allclose(measured, expected, rtol=0, atol=1e-5):
        raise ValueError(f"{stem}-{index}: measured {measured}, expected {expected}")
    return expected


def load(stem, index):
    label = f"{stem}-{index}"
    frame = json.loads((OUTPUT / f"{stem}.json").read_bytes())
    meta = compare(OUTPUT, label)
    candidate, = [c for c in frame["candidates"] if c["entity"] == meta["uuid"]]
    end = candidate["atEnd"]
    fixture_origin(stem, index, vec(end["origin"]))
    if (frame["overflow"] or end["status"] != "READY" or meta["ambiguous"] or meta["invalid"]
            or end["key"]["entity"] != meta["uuid"] or end["key"]["frame"] != frame["frame"]
            or meta["frame"] != frame["frame"]):
        raise ValueError(f"{label}: missing or incomplete surface")
    if not frame["requestedNs"] < end["startedNs"] <= end["finishedNs"] <= frame["completedNs"]:
        raise ValueError(f"{label}: unexpected pick/capture order")
    if candidate["atPick"]["status"] == "READY" or "key" in candidate["atPick"]:
        raise ValueError(f"{label}: published a surface before its completion")
    return frame, meta, candidate


def grid(frame, origin):
    # The first row is the actual game request. Other rays are offline only.
    ray = frame["ray"]
    live = [*vec(ray["origin"]), *vec(ray["unitDirection"]), ray["reach"], frame.get("wall", np.inf)]
    eye = origin + [-48, 21, 44]
    forward = (origin + [0, 6.6, 0]) - eye
    horizontal = np.cross(forward, [0, 1, 0])
    horizontal /= np.linalg.norm(horizontal)
    up = np.cross(horizontal, forward)
    up /= np.linalg.norm(up)
    rays = [live]
    for v in np.linspace(-24, 24, 21):
        for u in np.linspace(-36, 36, 33):
            d = forward + horizontal * u + up * v
            rays.append([*eye, *(d / np.linalg.norm(d)), 110., np.inf])
    return np.array(rays)


def reference(meta, origin, rays):
    pose = [meta[k] for k in ("a", "b", "blend", "scale", "yaw", "roll", "jaw", "stretch")]
    local = _posed_triangles(MESH, pose + [0] * 6)
    def trace(batch):
        values = _nearest_distances(local + (origin - batch[0, :3]), batch[:, 3:6], batch[0, 6])
        return np.where(values < batch[:, 7], values, np.inf)
    return np.concatenate([trace(rays[:1]), trace(rays[1:])])


def direct(queries):
    # Batch JVM startup outside the client's frame and capture timings.
    args, packets = [], []
    for label, (rays, origin) in queries.items():
        local = rays.copy()
        local[:, :3] -= origin
        args.append(str(OUTPUT / (label + ".tri")))
        packets.extend([struct.pack(">i", len(local)), local.astype(">f8").tobytes()])
    cmd = ["java", "-cp", product(),
           str(ROOT / "lab/fixture/ReplayMotion.java"), *args]
    data = subprocess.run(cmd, input=b"".join(packets), stdout=subprocess.PIPE, check=True).stdout
    return dict(zip(queries, np.frombuffer(data, dtype=">f8").reshape(len(args), -1)))


def replay(cases, expected_digest=None):
    verify()
    digest = digest_file(product())
    if expected_digest is not None and digest != expected_digest:
        raise ValueError("Motion replay JAR provenance mismatch")
    verify_capture(OUTPUT, cases, digest)
    queries, recordings = {}, []
    for case in cases:
        for index in range(2):
            before, after = f"{case}-before", f"{case}-after"
            _, old, prior = load(before, index)
            frame, meta, row = load(after, index)
            end, prediction = row["atEnd"], row["prediction"]
            check_order(case if not index or case == "reload" else "control",
                        prior["atEnd"]["key"], end["key"], prediction)
            if not index:
                changed = dict(wing=meta["a"] != old["a"] and 0 < meta["blend"] < 1,
                               bite=abs(meta["jaw"] - old["jaw"]) > .01, roll=meta["roll"] > 1,
                               scale=meta["scale"] != old["scale"],
                               teleport=np.linalg.norm(vec(end["origin"]) - vec(prior["atEnd"]["origin"])) > 10,
                               reload=True)
                if not changed[case]:
                    raise ValueError(f"{case}: missing required motion")
                if case in ("wing", "bite", "roll") and prediction["status"] != "READY":
                    raise ValueError(f"{case}: missing previous-frame control")
                primary = meta
            elif meta["uuid"] == primary["uuid"] or meta["scale"] == primary["scale"]:
                raise ValueError(f"{case}: missing two distinct identities at different scales")
            origin = fixture_origin(after, index, vec(end["origin"]))
            rays = grid(frame, origin)
            name, prev = f"{after}-{index}", f"{before}-{index}"
            # Replay production queries with measured coordinates. Only the
            # independent reference should use the commanded origin.
            queries[name] = (rays, vec(end["origin"]))
            if prediction["status"] == "READY":
                if prediction["finishedNs"] > frame["requestedNs"]:
                    raise ValueError(f"{case}: late prediction")
                queries[prev] = (rays, vec(prediction["origin"]))
            recordings.append((name, prev, frame, meta, old, row, origin))

    distances = direct(queries)
    results = {}
    for name, prev, frame, meta, old, row, origin in recordings:
        rays, measured_origin = queries[name]
        truth = reference(meta, origin, rays)
        data = {"rays": rays, "reference": truth, "origin": origin, "measured_origin": measured_origin}
        end = row["atEnd"]
        summary = dict(requested=frame["frame"], entity=meta["uuid"], available=end["key"]["frame"],
                       max_coordinate_error=max(meta["max_coordinate_error"], old["max_coordinate_error"]),
                       capture_ns=end["finishedNs"] - end["startedNs"],
                       delay_ns=end["finishedNs"] - frame["requestedNs"])
        for strategy, measured in (("atPick", None), ("prediction", distances.get(prev)), ("atEnd", distances[name])):
            item = row[strategy]
            if measured is not None:
                live = item.get("hit", {}).get("distance", np.inf)
                if not np.isclose(live, measured[0], rtol=0, atol=1e-8):
                    raise ValueError(f"{name}: {strategy} disagrees with live Direct query")
                data[strategy] = measured
            summary[strategy] = dict(status=item["status"], available=item.get("key", {}).get("frame"),
                                     live=metrics(truth[:1], None if measured is None else measured[:1]),
                                     offline=metrics(truth[1:], None if measured is None else measured[1:]))
        np.savez(OUTPUT / (name + ".npz"), **data)
        results[name] = summary
    if digest_file(product()) != digest:
        raise ValueError("JAR changed during motion replay")
    verify_capture(OUTPUT, cases, digest)
    (OUTPUT / "results.json").write_text(json.dumps(results, indent=2))
    return results


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--hidden", action="store_true")
    source.add_argument("--replay", action="store_true")
    parser.add_argument("--cases", default=",".join(CASES))
    parser.add_argument("--acceptance", action="store_true", help="Keep T6 captures separate from T4/T5")
    args = parser.parse_args()
    if args.acceptance:
        OUTPUT = ROOT / "build/evidence/acceptance/motion"
    cases = args.cases.split(",")
    if set(cases) - set(CASES) or len(cases) != len(set(cases)):
        parser.error(f"Choose distinct cases from {CASES}")
    if args.hidden:
        capture(cases)
    for label, result in replay(cases).items():
        print(label, result["requested"], result["prediction"]["status"], result["atEnd"]["offline"])
