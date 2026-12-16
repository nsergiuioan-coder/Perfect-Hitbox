"""Offline dependency audit and minimal core execution, with no Minecraft on the classpath."""
import argparse
import csv
from pathlib import Path
import struct
import subprocess
import tempfile
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "build/evidence/acceptance"
CORE = ROOT / "core/build/libs/core.jar"


def product():
    jar, = (ROOT / "mod/build/libs").glob("perfecthitbox-*.jar")
    return jar


def check_core():
    deps = subprocess.check_output(["jdeps", "--print-module-deps", CORE], text=True)
    with ZipFile(CORE) as core, ZipFile(product()) as mod:
        for path in core.namelist():
            if path.endswith(".class") and core.read(path) != mod.read(path):
                raise ValueError(f"{path} differs in product")
        for path in mod.namelist():
            body = path.lower().encode() + mod.read(path).lower()
            # Only the optional @Pseudo target strings and override guard are expected.
            # A class reference or method parameter using a Gecko type still fails.
            if path == "perfecthitbox/client/mixin/GeoCubeMixin.class":
                body = body.replace(b"software.bernie.geckolib.cache.object.geocube", b"", 1)
            if path == "perfecthitbox/client/mixin/GeoRendererMixin.class":
                body = body.replace(b"software.bernie.geckolib.renderer.georenderer", b"", 1)
                body = body.replace(b"rendercube(lcom/mojang/blaze3d/vertex/posestack;"
                                    b"lsoftware/bernie/geckolib/cache/object/geocube;"
                                    b"lcom/mojang/blaze3d/vertex/vertexconsumer;iii)v", b"", 1)
                body = body.replace(b"lsoftware/bernie/geckolib/cache/object/geocube;quads()"
                                    b"[lsoftware/bernie/geckolib/cache/object/geoquad;", b"", 1)
            if path == "perfecthitbox/client/Preload$1.class":
                body = body.replace(b"software.bernie.geckolib.renderer.georenderer", b"", 1)
            if any(w in body for w in (b"tensura", b"geckolib", b"charybdis", b"bench/", b"midnight")):
                raise ValueError(f"Forbidden dependency in {path}")
    with tempfile.TemporaryDirectory() as tmp:
        mesh = Path(tmp) / "plane.tri"
        mesh.write_bytes(struct.pack(">9d", -1, -1, 2, 1, -1, 2, 0, 1, 2))
        command = ["java", "-Ddual=true", "-cp", CORE, ROOT / "lab/fixture/ReplayMotion.java", mesh]
        query = struct.pack(">i8d", 1, 0, 0, 0, 0, 0, 1, 3, 5)
        result = subprocess.check_output(command, input=query)
        if struct.unpack(">2d", result) != (2., 2.):
            raise ValueError("Core smoke test failed")
    return set(deps.strip().split(","))


# Conservative assessment of data available independently of a rendering client.
FAMILIES = [
    ("vanilla: cow", "dimensioni e AABB", "tick, movimento, rotazioni e scala",
     "no", "Modello a cubi e trasformazioni dei pezzi valutati sul client"),
    ("ossa: megalodon", "risorsa geo nel JAR e dimensioni", "tick e stato server, risorsa animazioni nel JAR",
     "no", "Controller e matrici interpolate delle ossa non ricostruiti"),
    ("deformabile: boss", "mesh compressa nel JAR del modello", "tick, cue, orientamento, scala",
     "no", "Mancano posa interpolata verificata e deformazione equivalente sul server"),
]


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true", required=True)
    parser.parse_args()
    if check_core() != {"java.base"}:
        parser.error("Expected only java.base")
    OUT.mkdir(parents=True, exist_ok=True)
    with (OUT / "server-support.csv").open("w", newline="", encoding="utf-8") as file:
        csv.writer(file).writerows([("family", "geometry", "pose", "reproducible_in_P1", "fallback"), *FAMILIES])
    print("java.base only, Direct + BVH smoke OK, client's dependencies scanned")
