"""Remote combat controls on isolated Windows desktops, using loopback TCP."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import csv
import hashlib
import json
import os
from pathlib import Path
import shutil
import socket
import tempfile
import time
from zipfile import ZipFile

from hidden import hidden
from launch import Launch, empty_structure
from run import cache_generation, generation_option

HERE = Path(__file__).resolve().parent
LIVE = ["positive", "wall", "closer", "turnAway", "invisible", "reachReduced",
        "shortTeleport", "duplicate", "repeatPositive"]


def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def save(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def arguments():
    p = argparse.ArgumentParser(description=__doc__)
    generation_option(p)
    p.add_argument("--hidden", required=True, action="store_true")
    p.add_argument("--visual-sync", action="store_true", help="Enable synchronization on both endpoints")
    p.add_argument("--jar", required=True, type=Path, help="Perfect Hitbox JAR")
    p.add_argument("--launch", required=True, type=Path, help="Local ModDevGradle launch.json")
    p.add_argument("--runtime-log", type=Path, help="Gradle --info log when launch.cp is empty")
    p.add_argument("--cache", required=True, type=Path, help="Directory containing the .ph files")
    p.add_argument("--out", type=Path, help="New results directory")
    p.add_argument("--check", action="store_true", help="Preflight only. No Java or file creation.")
    modes = p.add_mutually_exclusive_group()
    modes.add_argument("--live", action="store_true", help="Require a witnessed correction on unmodified TCP")
    modes.add_argument("--hold-echo", action="store_true", help="Delay attack receipts with their proposals")
    p.add_argument("--hold", type=int, choices=range(2, 7), help="Server ticks to hold proposals (default 2)")
    p.add_argument("--latency-ms", type=int, help="Override the vanilla listener latency only (0..1000)")
    a = p.parse_args()
    if not a.check and (not a.out or a.out.exists()):
        p.error("Supply --out with a new directory name")
    if a.live and (a.hold is not None or a.latency_ms is not None):
        p.error("--live does not allow packet delay or a latency override")
    if a.latency_ms is not None and not 0 <= a.latency_ms <= 1000:
        p.error("--latency-ms must be in 0..1000")
    a.latency_ms = -1 if a.latency_ms is None else a.latency_ms
    a.mode = "live" if a.live else "paired" if a.hold_echo else "proposal"
    a.hold = 0 if a.live else (a.hold or 2)
    a.jar = a.jar.resolve(strict=True)
    if a.jar.suffix.lower() != ".jar" or a.jar.name.lower() in {"phlab.jar", "phclient.jar"}:
        p.error("Invalid product JAR name")
    a.deps = []
    a.profiles = sorted(f for f in a.cache.glob("*.ph") if f.is_file())
    if not a.profiles:
        p.error("Supply --cache with the directory containing the pose files")
    a.sources = [HERE/"GuardRemoteServer.java", HERE/"GuardRemoteClient.java"]
    if a.live:
        a.sources.append(HERE/"GuardRemoteProbe.java")
    for path in a.sources:
        if not path.is_file():
            p.error(f"Missing fixture {path.name}")
    required = {"Melee", "Melee$Selection", "Vec"}
    if a.hold_echo or a.live:
        required.update({"RemoteTimingServer", "FrameSync", "FrameSync$Echo", "FrameWindow",
                         "client/FrameReceipt", "Melee$Timing", "Melee$Phase"})
    with ZipFile(a.jar) as z:
        a.generation = cache_generation(a, z)
        missing = {f"perfecthitbox/{name}.class" for name in required}.difference(z.namelist())
        if missing:
            p.error(f"Missing product classes: {sorted(missing)}")
    a.digest = sha(a.jar)
    return a


def fixtures(a, launch, work):
    classes = work/"classes"
    classes.mkdir()
    cp = os.pathsep.join(path.as_posix() for path in launch.cp)
    args = work/"compile.args"
    args.write_text('-proc:none -encoding UTF-8 -cp "' + cp + '"', encoding="utf-8")
    hidden([str(launch.javac), "-J-Dfile.encoding=UTF-8", "@"+str(args), "-d", str(classes),
            *map(str, a.sources)], work, a.out/"javac.log", seconds=90)
    for mod, profile in (("phlab", "game"), ("phclient", "client")):
        game = work/profile
        mods = game/"mods"
        mods.mkdir(parents=True)
        shutil.copyfile(a.jar, mods/a.jar.name)
        if sha(mods/a.jar.name) != a.digest:
            raise RuntimeError("Product changed during staging")
        target = game/"config/perfecthitbox"/a.generation
        target.mkdir(parents=True)
        for f in a.profiles:
            shutil.copyfile(f, target/f.name)
        with ZipFile(mods/(mod+".jar"), "w") as archive:
            metadata = ('modLoader="javafml"\nloaderVersion="[4,)"\nlicense="Private"\n'
                        f'[[mods]]\nmodId="{mod}"\nversion="1.0"\ndisplayName="Remote controls"\n')
            if mod == "phlab":
                archive.writestr("data/phlab/structure/empty.nbt", empty_structure())
                if a.live:
                    metadata += '[[mixins]]\nconfig="guardremote.mixins.json"\n'
                    archive.writestr("guardremote.mixins.json", json.dumps({
                        "required": True, "minVersion": "0.8", "package": "phlab.probe",
                        "compatibilityLevel": "JAVA_21", "mixins": ["GuardRemoteProbe"],
                        "injectors": {"defaultRequire": 1}}))
            archive.writestr("META-INF/neoforge.mods.toml", metadata)
            for f in sorted((classes/mod).rglob("*.class")):
                archive.write(f, f.relative_to(classes))
        save(a.out/("mods.json" if mod=="phlab" else "client-mods.json"),
             {f.name: sha(f) for f in mods.glob("*.jar")})


def run(a, launch, work):
    game, client = work/"game", work/"client"
    (game/"server.properties").write_text("server-ip=127.0.0.1\nserver-port=0\n", encoding="ascii")
    (client/"options.txt").write_text(
        "version:3465\nrenderDistance:4\nmaxFps:60\nfullscreen:false\npauseOnLostFocus:false\n"
        "soundCategory_master:0.0\ntutorialStep:none\nonboardAccessibility:false\n"
        "skipMultiplayerWarning:true\n", encoding="ascii")
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    props = {"lab.port": port, "lab.sync": work, "lab.holdEcho": str(a.hold_echo).lower(),
             "lab.live": str(a.live).lower()}
    if a.visual_sync:
        props["perfecthitbox.visualSync"] = "true"
    servercmd = launch.command(work, {**props, "lab.hold": a.hold, "lab.latency": a.latency_ms,
        "neoforge.gameTestServer": "true", "neoforge.enabledGameTestNamespaces": "phlab"}, server=True)
    clientcmd = launch.command(work, props)
    clientcmd[1] = "-Xmx2500m"

    def server():
        try:
            hidden(servercmd, game, a.out/"server.log", seconds=210)
        finally:
            (work/"stop").touch()

    try:
        with ThreadPoolExecutor(1) as pool:
            task = pool.submit(server)
            try:
                deadline = time.monotonic()+65
                while not (work/"listen").is_file():
                    if task.done():
                        task.result()
                        raise RuntimeError("Server exited before opening TCP listener")
                    if time.monotonic() > deadline:
                        raise TimeoutError("No TCP listener")
                    time.sleep(.15)
                hidden(clientcmd, client, a.out/"client.log", seconds=140)
            finally:
                if not (work/"complete").is_file():
                    (work/"abort").touch()
            task.result()
    finally:
        if (work/"remote.csv").is_file():
            shutil.copyfile(work/"remote.csv", a.out/"remote.csv")
    if not (work/"complete").is_file():
        raise RuntimeError("Server did not complete all scenarios")


def report(a):
    with (a.out/"remote.csv").open(newline="", encoding="utf-8") as f:
        rows = list(csv.DictReader(f))
    lines = (a.out/"client.log").read_text(encoding="utf-8", errors="replace").splitlines()
    sends = [line.split() for line in lines if line.startswith("GUARD_TX ")]
    for i, (r, tx) in enumerate(zip(rows, sends, strict=True)):
        if (tx[1], tx[2], tx[4]) != (str(i), r["scenario"], r["packets"]):
            raise RuntimeError("Inconsistent client/server proposal records")
        if a.live:
            continue
        if int(r["heldTicks"]) != a.hold+(9 if r["scenario"]=="expired" else 0):
            raise RuntimeError("Unexpected proposal delay")
        if a.latency_ms>=0 and int(r["listenerMs"])!=a.latency_ms:
            raise RuntimeError("Listener latency override failed")
        if (r["heldEcho"]=="true")!=a.hold_echo or (a.hold_echo and r["sawEcho"]!="true"):
            raise RuntimeError("Incorrect attack receipt handling")
    if a.live:
        final = [r for r in rows if r["retry"]=="false"]
        if [r["scenario"] for r in final] != LIVE:
            raise RuntimeError("Incomplete live controls")
        gaps = [r["scenario"] for r in final if r["witnessed"]!="true"]
        failed = [r["scenario"] for r in final if r["witnessed"]=="true" and r["pass"]!="true"]
        hits = [r["scenario"] for r in rows if int(r["attacks"])>int(r["expected"])
                or (r["expected"]=="0" and float(r["hpDrop"])!=0)]
        result = dict(mode=a.mode, cases=len(final), attempts=len(rows), unwitnessed=gaps,
                      witnessed_failures=failed, unexpected_hits=hits,
                      passed=sum(r["pass"]=="true" for r in final))
        return result, bool(gaps or failed or hits)
    if not len(rows)==len(set(r["scenario"] for r in rows))==26:
        raise RuntimeError("Incomplete delayed controls")
    failed = [r["scenario"] for r in rows if r["pass"]!="true"]
    probes = {r["scenario"]: r["attacks"] for r in rows if r["expected"]=="-1"}
    result = dict(mode=a.mode, cases=len(rows), mandatory=len(rows)-len(probes), failed=failed,
                  observations=probes, estimated_shifts=sum(float(r["estimatedShift"])>0 for r in rows),
                  ordinary_forwarded_during_holds=sum(int(r["ordinaryForwarded"]) for r in rows))
    for field in ("sawEcho", "heldEcho", "armed", "frameEligible"):
        result[field] = sum(r[field]=="true" for r in rows)
    return result, bool(failed)


def main():
    a = arguments()
    launch = Launch(a)
    settings = dict(mode=a.mode, sha256=a.digest, generation=a.generation, hold_ticks=a.hold, hold_echo=a.hold_echo,
                    override_listener_ms=a.latency_ms, transport="loopback TCP", visual_sync=a.visual_sync,
                    server="NeoForge GameTestServer", client="NeoForge client",
                    profiles=len(a.profiles), sources={p.name:sha(p) for p in a.sources})
    print(json.dumps(settings, indent=2), flush=True)
    if a.check:
        return 0
    a.out.mkdir(parents=True)
    save(a.out/"settings.json", settings)
    save(a.out/"profiles.json", {p.name:sha(p) for p in a.profiles})
    with tempfile.TemporaryDirectory(prefix="ph-guard-") as directory:
        work = Path(directory).resolve()
        fixtures(a, launch, work)
        run(a, launch, work)
    result, failed = report(a)
    save(a.out/"summary.json", result)
    print(json.dumps(result, indent=2))
    return int(failed)


if __name__=="__main__":
    raise SystemExit(main())
