"""Build the isolated test profile and compare full renderer streams and surfaces."""

from argparse import ArgumentParser
from hashlib import sha256
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from zipfile import ZipFile

import numpy as np

from hidden import hidden
from reference import MANIFEST, _posed_triangles, _require_hash

LAB = MANIFEST.parent.resolve()
ROOT = LAB.parent
DATA = json.loads(MANIFEST.read_bytes())
PROFILE = DATA["lab"]
WORK = (LAB / PROFILE["work"]).resolve()
MESH = LAB / DATA["mesh"]["path"]
ARCHIVE = LAB / DATA["archive"]["path"]
EVIDENCE = ROOT / "build/evidence/capture"
MIXIN = "local/midnight/mixin/BossMixin.class"


def digest_file(path):
    return sha256(path.read_bytes()).hexdigest()


def save_recording(game, output, names, digest):
    # Hash only files from this isolated run, never leftovers in the destination.
    manifest = output / "capture.json"
    manifest.unlink(missing_ok=True)
    hashes = {}
    for name in names:
        hashes[name] = digest_file(game / name)
        shutil.copyfile(game / name, output / name)
    temp = manifest.with_suffix(".tmp")
    temp.write_text(json.dumps(dict(product_sha256=digest, files_sha256=hashes), indent=2))
    temp.replace(manifest)


def verify_recording(root, names, digest):
    path = root / "capture.json"
    if not path.exists():
        raise ValueError(f"{root}: unverified capture provenance")
    manifest = json.loads(path.read_bytes())
    if manifest.get("product_sha256") != digest:
        raise ValueError(f"{root}: product provenance mismatch")
    for name in names:
        file = root / name
        if not file.is_file() or manifest["files_sha256"].get(name) != digest_file(file):
            raise ValueError(f"{file}: capture provenance mismatch")
    return manifest["files_sha256"]


def verify():
    for path, key in [(MESH, "mesh"), (ARCHIVE, "archive")]:
        _require_hash(path.read_bytes(), DATA[key]["sha256"], str(path))
    for name, digest in PROFILE["files"].items():
        _require_hash((WORK / name).read_bytes(), digest, name)
    checkout = next(p for p in MESH.parents if (p / ".git").exists())
    git = ["git", "-C", str(checkout)]
    if (subprocess.check_output(git + ["rev-parse", "HEAD"], text=True).strip() != PROFILE["commit"]
            or subprocess.check_output(git + ["status", "--porcelain", "--untracked-files=no"])):
        raise ValueError("Original checkout is not the expected unmodified revision")
    for path in (checkout / "src/main").rglob("*"):
        if path.is_file() and path.read_bytes() != (WORK / "neo" / path.relative_to(checkout)).read_bytes():
            raise ValueError(f"Local build input differs from checkout: {path}")


def compile_lab(directory, sources, classpath):
    directory.mkdir(parents=True, exist_ok=True)
    argfile = directory.parent / (directory.name + ".args")
    argfile.write_text('-proc:none -encoding UTF-8 -cp "' + classpath.replace("\\", "/") + '"')
    subprocess.run(["javac", "@" + str(argfile), "-d", directory, *sources], check=True)


def control(profile):
    original, control_jar = WORK / PROFILE["original"], WORK / PROFILE["control"]
    cp = json.loads((WORK / "neo/launch.json").read_bytes())["compile"]
    source = profile / "BossMixin.java"
    with ZipFile(ARCHIVE) as archive:
        source.write_bytes(archive.read("measurement-source/BossMixin.java"))
    classes = profile / "control"
    compile_lab(classes, [source], cp + os.pathsep + str(original))
    with ZipFile(original) as a, ZipFile(control_jar) as b:
        if a.namelist() != b.namelist() or [k for k in a.namelist() if a.read(k) != b.read(k)] != [MIXIN]:
            raise ValueError("Unexpected change to control archive")
        if b.read(MIXIN) != (classes / MIXIN).read_bytes():
            raise ValueError("Recompiled control differs from archived source")
    return cp, control_jar


def prepare(profile, fixture, product=True):
    verify()
    game = profile / "game"
    mods = game / "mods"
    mods.mkdir(parents=True)
    cp, jar = control(profile)
    for name in PROFILE["files"]:
        if name.startswith("neo/run/mods/"):
            shutil.copyfile(WORK / name, mods / Path(name).name)
    shutil.copyfile(jar, mods / "control.jar")
    cp += os.pathsep + str(jar)
    if product or fixture == "Timing.java":
        product_jar, = (ROOT / "mod/build/libs").glob("perfecthitbox-*.jar")
        # Compile identical fixture classes for A/B. The optional observer is only
        # loaded in B. A has no product on its game classpath or in its mods.
        if product:
            shutil.copyfile(product_jar, mods / "perfecthitbox.jar")
        cp += os.pathsep + str(product_jar)
    classes = profile / "fixture"
    sources = [LAB / "fixture" / fixture]
    if fixture == "Scene.java":
        sources.append(LAB / "fixture/MotionScene.java")
    compile_lab(classes, sources, cp)
    with ZipFile(mods / "fixture.jar", "w") as out:
        out.writestr("META-INF/neoforge.mods.toml",
                     'modLoader="javafml"\nloaderVersion="[4,)"\nlicense="Private"\n'
                     '[[mods]]\nmodId="bench"\nversion="1.0"\ndisplayName="Lab"\n')
        for path in classes.rglob("*.class"):
            out.write(path, path.relative_to(classes))
    (game / "options.txt").write_text("""version:3465
autoJump:false
renderDistance:6
simulationDistance:5
graphicsMode:0
entityDistanceScaling:1.0
maxFps:260
enableVsync:false
fullscreen:false
pauseOnLostFocus:false
soundCategory_master:0.0
tutorialStep:none
onboardAccessibility:false
skipMultiplayerWarning:true
showAutosaveIndicator:false
""")
    return game


def command(properties):
    with (WORK / "ninfo.log").open() as source:
        raw = next(x for x in source if " Command: " in x).split(" Command: ")[1].strip().split()
    cp = raw[raw.index("-cp") + 1].split(";")[2:]  # exclude the original mod's classes/resources
    if not all(Path(p).is_file() for p in cp):
        raise ValueError("Incomplete NeoForge runtime classpath")
    config = WORK / "neo/build/moddev"
    return [raw[0], "-Xmx2500m", "-Xms512m", "-XX:ActiveProcessorCount=4", "-Dfile.encoding=UTF-8",
            *(f"-D{k}={v}" for k, v in properties.items()), "@" + str(config / "clientRunVmArgs.txt"),
            "-cp", ";".join(cp), "net.neoforged.devlaunch.Main", "@" + str(config / "clientRunProgramArgs.txt")]


def triangles(path):
    return np.fromfile(path, dtype=">f8").reshape(-1, 3, 3)


def compare(directory, label):
    meta = json.loads((directory / f"{label}.json").read_bytes())
    actual = triangles(directory / f"{label}.tri")
    pose = [meta[k] for k in ("a", "b", "blend", "scale", "yaw", "roll", "jaw", "stretch")]
    expected = _posed_triangles(MESH, pose + [0] * 6)
    if actual.shape != (10328, 3, 3) or actual.shape != expected.shape:
        raise ValueError(f"{label} face mismatch: {actual.shape}")
    # Renderer order is fixed. A bijection by index also proves multiset equality,
    # including duplicate triangles, without rounding near a tolerance boundary.
    error = np.max(np.abs(actual - expected))
    if not np.isfinite(error) or error > 0.001:
        raise ValueError(f"{label} triangle mismatch: {error}")
    return dict(meta, max_coordinate_error=error)


def capture(poses):
    EVIDENCE.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT / "build") as tmp:
        game = prepare(Path(tmp), "Scene.java")
        jar = game / "mods/perfecthitbox.jar"
        digest = digest_file(jar)
        try:
            hidden(command({"poses": ",".join(map(str, poses))}), game, EVIDENCE / "client.log")
        finally:
            verify()
        if digest_file(jar) != digest:
            raise ValueError("JAR changed during pose capture")
        results = {}
        for label in ["passive", *(f"pose-{p}" for p in poses), "beam"]:
            results[label] = compare(game, label)
        for label in ["cow", "cow-held", "skeleton", "skeleton-held", "layer-idle", "layer-cutout"]:
            results[label] = json.loads((game / f"{label}.json").read_bytes())
        for label, item in results.items():
            if label != "passive" and (item["forwarded"] != item["original"] or item["hash"] != item["baseline"]):
                raise ValueError(f"{label} changed the outgoing vertex stream")
            if item["faces"] < 1 or item["invalid"]:
                raise ValueError(f"{label} invalid")
        for p in poses:
            row = results[f"pose-{p}"]
            if row["a"] != p or row["blend"] or row["jaw"] or row["roll"] or row["vertices"] != 41312:
                raise ValueError(f"Unexpected controlled pose: {row}")
        if results["beam"]["forwarded"] <= results["beam"]["vertices"]:
            raise ValueError("Expected beam vertices in output")
        for label in ["cow", "skeleton"]:
            plain, held = results[label], results[label + "-held"]
            if plain["vertices"] != held["vertices"] or plain["faces"] != held["faces"]:
                raise ValueError(f"Held item included in {label} surface")
        if results["skeleton-held"]["forwarded"] <= results["skeleton"]["forwarded"]:
            raise ValueError("Skeleton did not draw the held item")
        if results["skeleton-held"]["ambiguous"]:
            raise ValueError("Known held item layer classified as ambiguous")
        idle, active = results["layer-idle"], results["layer-cutout"]
        if idle["ambiguous"] or not active["ambiguous"] or "entity_cutout_no_cull/AMBIGUOUS" not in active["passes"]:
            raise ValueError("Unknown layer must signal ambiguity only when requesting a buffer")
        if active["vertices"] != idle["vertices"] or active["forwarded"] != idle["forwarded"] + 4:
            raise ValueError("Expected unknown quad forwarded outside the measured body")
        (game / "results.json").write_text(json.dumps(results, indent=2))
        files = [label+ext for label in results for ext in (".tri", ".json")]
        save_recording(game, EVIDENCE, files + ["results.json"], digest)
    return results


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--scene", choices=["boss"], required=True)
    parser.add_argument("--pose", type=int, choices=range(40), default=27)
    parser.add_argument("--all", action="store_true")
    parser.add_argument("--hidden", action="store_true", required=True)
    args = parser.parse_args()
    print(json.dumps(capture(range(40) if args.all else [args.pose]), indent=2))
