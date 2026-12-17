"""Minecraft 1.21.1 singleplayer attack and gap trials. See INTEGRATED.md."""
import argparse
import csv
import hashlib
import json
import os
from pathlib import Path
import shutil
import tempfile
from zipfile import ZipFile

from hidden import hidden
from launch import HERE, Launch
from run import cache_generation, generation_option

DATA=HERE/"integrated"
SOURCE=HERE/"IntegratedLink.java"
# Sorted, LF-separated filenames in the 320-profile set, shared across generations.
PROFILE_NAMES="afa7347a81ecc543a705beeba7c3efade8aed8f7d43a4480286ea77e8f7c89c3"
OPTIONS="""version:3465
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
"""


def load(path):
    return json.loads(path.read_bytes())


def save(path,data):
    path.write_text(json.dumps(data,indent=2)+"\n",encoding="utf-8")


def sha(path):
    with path.open("rb") as src:
        return hashlib.file_digest(src,"sha256").hexdigest()


def cases(mode):
    if mode=="vanilla":
        names="cow skeleton pig zombie sheep creeper villager chicken spider wolf".split()
        return ["minecraft:"+name for name in names]*20,[]
    if mode=="pack":
        ids=(DATA/"pack.txt").read_text(encoding="utf-8").splitlines()
        if len(set(ids))!=232 or len(ids)!=232:
            raise ValueError("Expected 232 distinct pack cases")
        return ids,[]
    probes=load(DATA/"probes.json")
    if len(probes)!=16:
        raise ValueError("Expected eight pairs of body/gap probes")
    for i,r in enumerate(probes):
        j=r["grid"]
        if (r["aim"]!=("body","gap")[i%2] or r["name"]!=probes[i-i%2]["name"] or
                not 0<=j<121 or r["x"]!=(j%11-5)*.136 or r["y"]!=(j//11+.47)*.106):
            raise ValueError("Invalid probe "+str(i))
    return [t["name"] for t in probes],probes


def arguments():
    p=argparse.ArgumentParser(description=__doc__)
    generation_option(p)
    p.add_argument("modes",nargs="+",choices=("probes","vanilla","pack"))
    p.add_argument("--hidden",action="store_true",required=True)
    p.add_argument("--check",action="store_true",help="Validate inputs and compile in a temporary directory, without launching Minecraft")
    for key in ("jar","launch","cache"):
        p.add_argument("--"+key,type=Path,required=True)
    p.add_argument("--runtime-log",type=Path,help="Gradle --info log when launch.cp is empty")
    p.add_argument("--mods",type=Path,help="Flat directory of the 29 extra JARs, needed for probes and pack")
    p.add_argument("--out",type=Path,help="New results directory")
    a=p.parse_args()
    if len(a.modes)!=len(set(a.modes)):
        p.error("Use each mode at most once")
    if not a.check and (not a.out or a.out.exists()):
        p.error("Supply --out with a new directory name")
    a.jar=a.jar.resolve(strict=True)
    with ZipFile(a.jar) as jar:
        if not {"perfecthitbox/Melee.class","perfecthitbox/client/AttackPick.class","perfecthitbox/PoseSync.class"}<=set(jar.namelist()):
            p.error("Expected a complete Perfect Hitbox JAR")
        a.generation=cache_generation(a,jar)
    a.digest=sha(a.jar)
    a.profiles=sorted(a.cache.resolve(strict=True).glob("*.ph"))
    names="\n".join(sorted(f.name for f in a.profiles))
    if hashlib.sha256(names.encode()).hexdigest()!=PROFILE_NAMES:
        p.error(f"Provide the complete set of 320 {a.generation} files directly in --cache")
    a.deps=[]
    if set(a.modes)-{"vanilla"}:
        if not a.mods:
            p.error("--mods is required for probes and pack")
        a.deps=sorted(a.mods.resolve(strict=True).glob("*.jar"))
        expected=load(DATA/"mods.json")
        actual={j.name:sha(j) for j in a.deps}
        changed=[n for n in sorted(set(actual)|set(expected)) if actual.get(n)!=expected.get(n)]
        if changed:
            p.error("Missing, additional or changed mod files: "+", ".join(changed))
    return a


def compile_fixture(launch,tmp):
    classes=tmp/"classes"
    classes.mkdir()
    args=tmp/"compile.args"
    cp=os.pathsep.join(path.as_posix() for path in launch.cp)
    args.write_text('-proc:none -encoding UTF-8 -cp "'+cp+'"',encoding="utf-8")
    log=tmp/"javac.log"
    try:
        hidden([str(launch.javac),"-J-Dfile.encoding=UTF-8","@"+str(args),"-d",str(classes),str(SOURCE)],
               tmp,log,seconds=90)
    except Exception:
        if log.exists():
            print(log.read_text(encoding="utf-8",errors="replace"))
        raise
    fixture=tmp/"fixture.jar"
    with ZipFile(fixture,"w") as z:
        z.writestr("META-INF/neoforge.mods.toml",
                   'modLoader="javafml"\nloaderVersion="[4,)"\nlicense="Private"\n'
                   '[[mods]]\nmodId="bench"\nversion="1.0"\ndisplayName="Lab"\n')
        for path in sorted(classes.rglob("*.class")):
            z.write(path,path.relative_to(classes))
    return fixture


def passed_probe(row):
    if (row["source"] not in ("CLICK","CLICK_VISUAL") or
            any(row[key]!="true" for key in ("client","onRay","withinMargin","nativePicked"))):
        return False
    if row["aim"]=="gap":
        return row["picked"]==row["server"]=="false" and float(row["hpDrop"])==0
    return (row["picked"]==row["server"]=="true" and row["canceled"]=="false"
            and float(row["hpDrop"])>0)


def summarize(mode,result):
    key="aim" if mode=="probes" else "mode"
    groups={}
    for group in sorted({r[key] for r in result}):
        rows=[r for r in result if r[key]==group]
        sent=sum(r["client"]=="true" for r in rows)
        allowed=sum(r["server"]=="true" and r["canceled"]=="false" for r in rows)
        groups[group]=dict(total=len(rows),sent=sent,allowed=allowed,
                           damage=sum(float(r["hpDrop"])>0 for r in rows))
        if mode=="probes":
            groups[group]["failures"]=[r["name"] for r in rows if not passed_probe(r)]
    return groups

def run(a,launch,mode,tmp,fixture):
    ids,probes=cases(mode)
    game=tmp/mode
    mods=game/"mods"
    mods.mkdir(parents=True)
    shutil.copyfile(a.jar,mods/"perfecthitbox.jar")
    shutil.copy(fixture,mods)
    if mode!="vanilla":
        for path in a.deps:
            shutil.copy(path,mods)
    cache=game/"config/perfecthitbox"/a.generation
    cache.mkdir(parents=True)
    for path in a.profiles:
        shutil.copy(path,cache)
    (game/"ids.txt").write_text("\n".join(ids),encoding="utf-8")
    (game/"options.txt").write_text(OPTIONS,encoding="utf-8")
    if probes:
        (game/"offsets.txt").write_text("\n".join(f"{r['aim']} {r['x']} {r['y']}" for r in probes),encoding="utf-8")
    props={"pack":str(mode!="vanilla").lower(),"lab.probes":str(bool(probes)).lower()}
    cmd=launch.command(game,props)
    jars={j.name:sha(j) for j in sorted(mods.glob("*.jar"))}
    if jars["perfecthitbox.jar"]!=a.digest:
        raise ValueError("Product changed during setup")
    print(mode,len(ids),"cases prepared for",a.digest[:12],a.generation,flush=True)
    if a.check:
        return
    out=a.out/mode
    out.mkdir()
    save(out/"mods.json",jars)
    save(out/"config.json",dict(mode=mode,jar=a.jar.name,sha256=a.digest,fixture=sha(SOURCE),
                                 generation=a.generation,cases=len(ids)))
    shutil.copy(game/"ids.txt",out)
    if probes:
        save(out/"probes.json",probes)
        shutil.copy(game/"offsets.txt",out)
    try:
        hidden(cmd,game,out/"client.log",seconds=300)
    finally:
        if (game/"link.csv").is_file():
            shutil.copy(game/"link.csv",out)
    with (out/"link.csv").open(newline="",encoding="utf-8") as file:
        result=list(csv.DictReader(file))
    if [r["name"] for r in result]!=ids or (probes and [r["aim"] for r in result]!=[r["aim"] for r in probes]):
        raise ValueError("Results incomplete or out of order")
    summary=summarize(mode,result)
    save(out/"summary.json",summary)
    print(mode,summary,flush=True)


def main():
    a=arguments()
    launch=Launch(a)
    with tempfile.TemporaryDirectory() as directory:
        tmp=Path(directory)
        fixture=compile_fixture(launch,tmp)
        if not a.check:
            a.out=a.out.resolve()
            a.out.mkdir(parents=True)
            save(a.out/"cache.json",{f.name:sha(f) for f in a.profiles})
            shutil.copy(tmp/"javac.log",a.out)
        for mode in a.modes:
            run(a,launch,mode,tmp,fixture)


if __name__=="__main__":
    main()
