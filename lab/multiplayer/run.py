"""Standalone Minecraft 1.21.1 TCP lab. Read README.md before running."""
import argparse
import concurrent.futures
import hashlib
import re
import secrets
import shutil
import tempfile
from pathlib import Path
from zipfile import ZipFile

from hidden import hidden
from launch import Launch, HERE
from link import LocalLink, listener
from results import collect, compare, precision, save


GENERATIONS=tuple(str(n) for n in range(6,16))


def generation_option(parser):
    parser.add_argument("--generation",choices=GENERATIONS,
        help="Pose cache generation. Defaults to the poses-vN folder name, then the product JAR.")


def cache_generation(a,jar):
    if a.generation:
        return "poses-v"+a.generation
    if a.cache.name in {"poses-v"+n for n in GENERATIONS}:
        return a.cache.name
    # Older generations are also listed in PoseSync. Only the active one
    # includes the config subdirectory in its constant.
    path="perfecthitbox/PoseSync.class"
    if path in jar.namelist():
        match=re.search(rb"perfecthitbox/poses-v([0-9]+)",jar.read(path))
        if match and match[1].decode() in GENERATIONS:
            return "poses-v"+match[1].decode()
    return "poses-v14"  # Legacy default for products without a generation marker.


def sha(path):
    with path.open("rb") as src:
        return hashlib.file_digest(src,"sha256").hexdigest()


def arguments():
    p=argparse.ArgumentParser(description=__doc__)
    generation_option(p)
    p.add_argument("--visual-sync",action="store_true",help="Enable the optional reference channel in both JVMs")
    p.add_argument("mode",choices=("accuracy","calibrate","perf"))
    p.add_argument("--hidden",action="store_true",required=True)
    p.add_argument("--check",action="store_true",help="Validate local inputs only. No Java or files created.")
    for key in ("jar","launch","cache"):
        p.add_argument("--"+key,type=Path,required=True)
    p.add_argument("--runtime-log",type=Path,help="Gradle --info log when launch.cp is empty")
    p.add_argument("--mods",type=Path,help="Flat directory of additional JARs shared by server and client")
    p.add_argument("--out",type=Path,help="New results directory")
    p.add_argument("--pack",action="store_true",help="Use the four fixed modded targets in order")
    group=p.add_argument_group("calibrate")
    group.add_argument("--passes",type=int,default=2)
    group.add_argument("--calibration-types",help="Comma-separated entity IDs for a custom calibration series at reach 16")
    group.add_argument("--cow-reach",type=int,choices=(3,12,16,20),default=3)
    group.add_argument("--settle",type=int,default=60,help="Server ticks after the last sample")
    group=p.add_argument_group("accuracy")
    group.add_argument("--transitions",type=Path,help="Server transition cache exported by calibrate")
    group.add_argument("--delays",default="0,30,60,100,150,250",help="Added RTT in ms")
    group.add_argument("--travel",type=float,default=1,help="Multiplier for lateral displacement in the moving and gap scenes")
    group.add_argument("--audit-visual",action="store_true",help="Log alpha.23 visual registration for each probe")
    group.add_argument("--cold-clock",action="store_true",help="Accuracy control only. Keep the optional ping cache cold")
    group.add_argument("--reaches",default="3,12,16,20")
    group.add_argument("--type",default="minecraft:cow")
    group.add_argument("--gap",action="store_true",help="Also send intentionally missed rays")
    group.add_argument("--static",action="store_true",help="Also test stationary targets")
    group.add_argument("--server-only",action="store_true",help="Remove Perfect Hitbox from client")
    group=p.add_argument_group("perf")
    group.add_argument("--guardians",action="store_true",help="Replace the mixed crowd with Guardians")
    group.add_argument("--scenes",default="32,100,300")
    group.add_argument("--boss",action="store_true",help="Single concurrent Charybdis, requires Tensura pack")
    group.add_argument("--order",choices=("off,on","on,off","off","on"),default="off,on")
    group.add_argument("--seconds",type=int,default=10)
    group.add_argument("--warm",type=int,default=5)
    group.add_argument("--reach",type=int,choices=(12,16,20),default=16)
    a=p.parse_args()
    if not a.check and (not a.out or a.out.exists()):
        p.error("Supply --out with a new directory name")
    if a.guardians and (a.mode!="perf" or a.boss):p.error("--guardians needs perf without --boss")
    if a.cold_clock and a.mode!="accuracy":p.error("--cold-clock needs accuracy")
    if (a.mode!="perf" and a.boss) or (a.mode=="perf" and a.pack) or (
            a.mode!="accuracy" and (a.gap or a.static or a.server_only or a.transitions)):
        p.error("Wrong mode for selected options")
    if not .25<=a.travel<=4:p.error("Use a travel multiplier between .25 and 4")
    if a.calibration_types and (a.mode!="calibrate" or a.pack):p.error("Use calibration types without --pack")
    if a.mode=="calibrate" and not a.pack and not a.calibration_types:
        p.error("Calibration requires --pack --mods <directory>")
    if not 1<=a.passes<=12 or not 1<=a.settle<=400:
        p.error("Use 1..12 calibration passes and 1..400 settle ticks")
    if not 3<=a.seconds<=60 or not 1<=a.warm<=25:
        p.error("Use 3..60 measured seconds and 1..25 warm seconds")
    a.scenes=["boss"] if a.boss else a.scenes.split(",")
    if not a.boss and (not set(a.scenes)<={"32","100","300"} or len(a.scenes)!=len(set(a.scenes))):
        p.error("Use each scene at most once")
    a.jar=a.jar.resolve(strict=True)
    if a.jar.suffix.lower()!=".jar" or a.jar.name.lower() in ("phlab.jar","phclient.jar"):
        p.error("Invalid product JAR name")
    a.cache=a.cache.resolve(strict=True)
    a.profiles=sorted(a.cache.glob("*.ph"))
    if not a.profiles:
        p.error("--cache must point directly to the directory containing the .ph files")
    a.transition_files=[]
    if a.transitions:
        a.transitions=a.transitions.resolve(strict=True)
        if a.transitions==a.cache:
            p.error("The transition directory must differ from the base poses directory")
        a.transition_files=sorted(a.transitions.glob("*.ph"))
        if not a.transition_files:
            p.error("--transitions must point directly to the exported .ph files")
    a.deps=sorted(a.mods.resolve(strict=True).glob("*.jar")) if a.mods else []
    if (a.mods or a.boss or a.pack) and not a.deps:
        p.error("Provide dependency JARs in --mods")
    for jar in [a.jar,*a.deps]:
        with ZipFile(jar) as z:
            if jar==a.jar:a.generation=cache_generation(a,z)
            if ("perfecthitbox/Melee.class" in z.namelist())!=(jar==a.jar):
                p.error("Provide Perfect Hitbox once, through --jar only")
            if jar==a.jar and (a.mode=="calibrate" or a.transitions) and not {
                "perfecthitbox/Transitions$Request.class","perfecthitbox/Transitions$Reply.class"
            }.issubset(z.namelist()):
                p.error("The JAR lacks transition protocol support")
    if any(f.name.lower() in (a.jar.name.lower(),"phlab.jar","phclient.jar") for f in a.deps):
        p.error("Duplicate JAR name")
    a.digest=sha(a.jar)
    a.cases=[]
    pack=["aquaculture:bluegill","cataclysm:modern_remnant","iceandfire:hippocampus","cataclysm:ignited_berserker"]
    if a.mode=="calibrate":
        scenes=[*zip((3,12,16,20),pack),(a.cow_reach,"minecraft:cow")]
        if a.calibration_types:
            names=a.calibration_types.split(",")
            if len(names)>32 or any(not re.fullmatch(r"[a-z0-9_.-]+:[a-z0-9_./-]+",name) for name in names):
                p.error("Supply up to 32 entity IDs")
            scenes=[(16,name) for name in names]
        a.cases=[f"{loop+1},{reach},{name}" for loop in range(a.passes) for reach,name in scenes]
    if a.mode=="accuracy":
        reaches=list(map(int,a.reaches.split(",")))
        delays=list(map(int,a.delays.split(",")))
        if not re.fullmatch(r"[a-z0-9_.-]+:[a-z0-9_./-]+",a.type):
            p.error("Invalid entity ID")
        if not all(1<=n<=20 for n in reaches) or not all(0<=n<=500 for n in delays):
            p.error("Use reaches 1..20 and delays 0..500")
        if a.pack and len(reaches)>4:
            p.error("The pack has four targets")
        for delay in delays:
            for j,reach in enumerate(reaches):
                name=pack[j] if a.pack else a.type
                entry=f"{delay},{reach},{name},"
                a.cases.append(entry+"moving")
                if a.gap:a.cases.append(entry+"gap")
                if a.static:a.cases.append(entry+"static")
        if len(a.cases)>120:p.error("Split the series to stay within the GameTest timeout")
    return a


def run_pair(a,launch,base,fixtures,mode):
    accuracy=a.mode=="accuracy"
    calibrating=a.mode=="calibrate"
    perf=a.mode=="perf"
    server_on=not perf or mode=="on"
    client_on=server_on and not a.server_only
    out=a.out/mode if perf else a.out
    out.mkdir(exist_ok=True)
    p=base/mode
    game,client=p/"game",p/"client"
    with listener() as sock:
        port=sock.getsockname()[1]
    for home,jar,enabled in zip((game,client),fixtures,(server_on,client_on)):
        mods=home/"mods"
        mods.mkdir(parents=True)
        for file in [jar,*a.deps]:shutil.copy(file,mods)
        if enabled:
            shutil.copy(a.jar,mods)
            if sha(mods/a.jar.name)!=a.digest:raise ValueError("JAR changed")
        elif (mods/a.jar.name).exists():
            raise RuntimeError("Unexpected product JAR in disabled profile")
        save(out/(home.name+"-mods.json"),{f.name:sha(f)for f in mods.glob("*.jar")})
    if server_on:
        target=game/"config/perfecthitbox"/a.generation
        target.mkdir(parents=True)
        for f in a.profiles:shutil.copy(f,target)
        if a.transition_files:
            destination=target.parent/"transitions-v1"
            destination.mkdir()
            for f in a.transition_files:shutil.copy(f,destination)
    prop="server-ip=127.0.0.1\nserver-port=0\n"
    if perf:prop+="view-distance=6\nsimulation-distance=6\n"
    (game/"server.properties").write_text(prop)
    if not perf:
        (p/"cases").write_text("\n".join(a.cases))
        options="version:3465\nrenderDistance:4\nmaxFps:60\nfullscreen:false\npauseOnLostFocus:false\nsoundCategory_master:0.0\ntutorialStep:none\nonboardAccessibility:false\nskipMultiplayerWarning:true\n"
    else:
        options="version:3465\nautoJump:false\nrenderDistance:6\nsimulationDistance:6\ngraphicsMode:0\nentityDistanceScaling:5.0\nmaxFps:260\nenableVsync:false\nfullscreen:false\npauseOnLostFocus:false\nsoundCategory_master:0.0\ntutorialStep:none\nonboardAccessibility:false\nskipMultiplayerWarning:true\nshowAutosaveIndicator:false\n"
    (client/"options.txt").write_text(options)
    (out/"options.txt").write_text(options)
    common={"lab.port":port,"lab.sync":p,"lab.product":str(client_on).lower()}
    if accuracy:
        common["lab.travel"]=a.travel
        if a.cold_clock:common["lab.coldClock"]="true"
        if a.audit_visual:common["lab.auditVisual"]="true"
    if a.guardians:common["lab.guardians"]="true"
    if a.visual_sync:common["perfecthitbox.visualSync"]="true"
    if calibrating:
        common.update({"lab.user":"PH"+secrets.token_hex(7),"lab.settle":a.settle})
    if perf:
        common.update({"lab.scenes":",".join(a.scenes),"lab.reach":a.reach,"lab.seconds":a.seconds,"lab.warm":a.warm})
    servercmd=launch.command(p,{**common,"neoforge.gameTestServer":"true","neoforge.enabledGameTestNamespaces":"phlab"},True)
    link=LocalLink(p,port) if accuracy else None
    if link:common["lab.port"]=link.local
    clientcmd=launch.command(p,common)
    if not perf:clientcmd[1]="-Xmx2500m"
    limit=130+(len(a.cases)*7 if not perf else len(a.scenes)*(a.warm+a.seconds+8))
    if calibrating:limit=145+len(a.cases)*6+a.settle//20
    def server():
        try:hidden(servercmd,game,out/"server.log",seconds=limit+10)
        finally:(p/"stop").touch()
    print("Launching hidden",mode,flush=True)
    marker=p/("results.txt" if accuracy else "complete")
    try:
        with concurrent.futures.ThreadPoolExecutor(1)as pool:
            task=pool.submit(server)
            try:hidden(clientcmd,client,out/"client.log",seconds=limit)
            finally:
                if not marker.exists():(p/"abort").touch()
            task.result()
    finally:
        if link:link.close()
        for path in p.iterdir():
            if path.name in ("cases","partial.csv") or (perf and path.is_file() and path.name!="server.args"):
                shutil.copy(path,out)
    if not marker.exists():raise RuntimeError("Incomplete test")
    if calibrating:
        if (p/"admin").read_text()!="4" or int(marker.read_text())!=len(a.cases):
            raise RuntimeError("Operator or scene validation failed")
        profiles=sorted((game/"config/perfecthitbox/transitions-v1").glob("*.ph"))
        if not profiles:raise RuntimeError("No transitions saved. Inspect the client and server logs")
        cache=out/"cache"
        cache.mkdir()
        for file in profiles:shutil.copy(file,cache)
        save(out/"calibration.json",dict(operator=4,spawns=len(a.cases),files={f.name:sha(f)for f in profiles}))
        print("Operator=4",len(a.cases),"spawns,",len(profiles),"transition files in",cache,flush=True)
    elif accuracy:
        shutil.copy(marker,out/"results.csv")
        precision(out,a.cases)
    else:
        return collect(a,out)


def main():
    a=arguments()
    launch=Launch(a)
    print("Product",a.digest,"runtime JARs",len(launch.runtime),a.generation,"profiles",len(a.profiles),
          "extra mods",len(a.deps),"transitions",len(a.transition_files),"server-only",a.server_only)
    if a.check:return
    a.out=a.out.resolve()
    a.out.mkdir(parents=True)
    save(a.out/"setup.json",dict(mode=a.mode,product=a.jar.name,sha256=a.digest,scenes=a.scenes,generation=a.generation,
        cases=a.cases,order=a.order,visual_sync=a.visual_sync,travel=a.travel,audit_visual=a.audit_visual,cold_clock=a.cold_clock,guardians=a.guardians,server_only=a.server_only,warm=a.warm,seconds=a.seconds,reach=a.reach,
        settle_ticks=a.settle,transitions={x.name:sha(x)for x in a.transition_files},
        profiles={x.name:sha(x) for x in a.profiles},sources={x.name:sha(x)for x in HERE.iterdir()if x.suffix in (".java",".py")}))
    with tempfile.TemporaryDirectory(prefix="ph-tcp-") as tmp:
        base=Path(tmp)
        fixtures=launch.fixtures(a,base)
        if a.mode!="perf":
            run_pair(a,launch,base,fixtures,a.mode)
        else:
            stats={mode:run_pair(a,launch,base,fixtures,mode) for mode in a.order.split(",")}
            if len(stats)==2:compare(a,stats)


if __name__=="__main__":
    main()
