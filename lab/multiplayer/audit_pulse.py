"""Recompute the alpha.23 combat and experimental renderer measurements."""
import csv
import hashlib
import json
import math
from collections import Counter
from pathlib import Path


def require(ok, message):
    if not ok:
        raise ValueError(message)


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read(path):
    return json.loads(path.read_bytes())


def rows(path):
    with path.open(newline="") as stream:
        return list(csv.DictReader(stream))


def combat(folder):
    events=rows(folder/"results.csv")
    cases=(folder/"cases").read_text().splitlines()
    require(len(events)==len(cases)==24, "Incomplete combat series")
    measurements=Counter()
    for i,(r,case) in enumerate(zip(events,cases,strict=True)):
        require(case==",".join(r[k] for k in ("rtt","reach","kind","mode")) and
                int(r["case"])==i and r["kind"]=="minecraft:guardian", "Unexpected case")
        measurements[r["rtt"],r["reach"],r["mode"]]+=1
        require(0<=int(r["accepted"])<=int(r["sent"])<=int(r["probes"]) and
                int(r["sent"])==int(r["accepted"])+int(r["misses"]), "Invalid count")
    require(measurements==Counter((delay,reach,mode) for delay in ("0","150")
        for reach in ("3","12","16","20") for mode in ("moving","static","gap")), "Repeated scene")
    out={}
    for delay in ("0","150"):
        out[delay]={}
        for mode in ("moving","static","gap"):
            group=[r for r in events if r["rtt"]==delay and r["mode"]==mode]
            out[delay][mode]={k:sum(int(r[k]) for r in group) for k in ("accepted","sent","probes")}
    return out


def performance(folder):
    setup=read(folder/"setup.json")
    require(setup["guardians"] and setup["visual_sync"] and not setup["debug"],"Unexpected FPS mode")
    require(setup["scenes"]==["32","100"],"Wrong crowd")
    results={"testedBuild":setup["sha256"]}
    for index,name in enumerate(setup["scenes"]):
        scores={}
        for arm in ("off","on"):
            path=folder/arm
            metrics=read(path/"metrics.json")[name]
            frames=list(map(int,(path/f"frames{index}.csv").read_text().splitlines()[1:]))
            require(sum(frames)>=setup["seconds"]*1e9 and min(frames)>0,"Frame times")
            require(metrics["count"]==metrics["moving"]==int(name),"Actor counts")
            scores[arm]=len(frames)*1e9/sum(frames)
            require(math.isclose(scores[arm],metrics["fps"]),"FPS calculation")
        scores["lossPercent"]=100*(1-scores["on"]/scores["off"])
        scores["pulseSessions"]=int((folder/"on"/f"dynamic{index}").read_text())
        require(scores["pulseSessions"]==int(name),"Incomplete activation")
        counters=folder/"on"/f"direct{index}"
        if counters.exists():
            attempts,hits,broken=map(int,counters.read_text().split(","))
            require(0<hits<=attempts and broken==0, "Inconsistent traversal")
            scores["cumulativeFastDraws"]=hits
        results[name]=scores
    return results


def verify(root):
    root=Path(root)
    tests=read(root/"tests.json")
    require(all(int(s[k])==0 for s in tests for k in ("failures","errors","skipped")), "Core tests")
    jar=sha(root/"perfecthitbox-0.6.0-alpha.23.jar")
    final=root/"final23"
    config=read(final/"configuration.json")
    require(config["sha"]==jar and config["visual"] and config["travel"]==1.65,"Combat setup")
    for folder,label,n in (("poses-v13","profiles",320),("transitions-v1","transitions",2)):
        files={f.name:sha(f) for f in (root/folder).glob("*.ph")}
        require(len(files)==n and files==read(final/(label+".json")),"Cache hashes")
    live=root/"live23"
    require(read(live/"settings.json")["sha256"]==jar and read(live/"profiles.json")==read(final/"profiles.json"),
            "Guard build")
    checks=rows(live/"remote.csv")
    require(len({r["scenario"] for r in checks})==9 and read(live/"summary.json")["passed"]==9 and
            all(r["pass"]=="true" for r in checks if r["witnessed"]=="true"),"Guard failure")
    data=dict(sha=jar,core=sum(int(s["tests"]) for s in tests),guard=9)
    for name in ("sweep23","guarded23","final23"):
        data[name]=combat(root/name)
    for name in ("pulseFPS23","direct23"):
        data[name]=performance(root/name)
    return data


if __name__=="__main__":
    print(json.dumps(verify("."),indent=2))
