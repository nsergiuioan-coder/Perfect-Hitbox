"""Verify the paired visual experiment from raw TCP lab JSON. Python 3.11+."""
from collections import Counter, defaultdict
from pathlib import Path
import contextlib, csv, hashlib, io, json, math, sys
from evaluate import audit


def require(ok, message):
    if not ok:
        raise ValueError(message)


def read(path):
    return json.loads(path.read_bytes())


def distance(a, b):
    require(len(a)==len(b)==121 and set(a+b)<=set("01"), "Invalid ray mask")
    return sum(i!=j for i,j in zip(a,b,strict=True))


def compare(folder):
    config=read(folder/"setup.json")
    with contextlib.redirect_stdout(io.StringIO()):
        audit(folder)
    report=read(folder/"evaluated.json")
    both=config["visualClient"] and config["visualServer"]
    result=defaultdict(Counter)
    samples=defaultdict(list)
    for name, actors in report["samples"].items():
        for actor in actors:
            i=actor["index"]
            client=read(folder/f"samples/client{i}.json")
            server=read(folder/f"samples/server{i}.json")
            original=corrected=0
            stats=result[name]
            for a,b in zip(client["poses"],server["poses"],strict=True):
                original+=distance(a["originalMask"],b["mask"])
                corrected+=distance(a["mask"],b["mask"])
                stats["changed"]+=distance(a["originalMask"],a["mask"])
                stats["repeatChanges"]+=distance(a["originalMask"],a["repeatMask"])
                stats["unmatched"]+=a["unmatchedRays"]+a["unmatchedNoiseRays"]
                stats["rays"]+=121
                for key in ("maxDisplacement","maxRawDrift"):
                    if key in a:
                        require(math.isfinite(a[key]) and a[key]>=0, "Invalid displacement")
                        stats[key]=max(stats[key],a[key])
                if config.get("dispatcher"):
                    diff=a["displayedVsClick"]
                    require(diff==-1 or math.isfinite(diff) and diff>=0, "Invalid dispatcher distance")
                    if diff==-1:
                        stats["unmatchedDraws"]+=1
                    else:
                        stats["matchedDraws"]+=1
                        stats["maxDisplayError"]=max(stats["maxDisplayError"],diff)
            require(actor["errors"]==corrected, "Reported errors disagree")
            samples[name].append([original,corrected])
            stats["original"]+=original
            stats["corrected"]+=corrected
            stats["originalPass"]+=int(original<=7)
            stats["correctedPass"]+=int(corrected<=7)
            stats["actors"]+=1
            if not both:
                require(stats["changed"]==stats["maxDisplacement"]==stats["unmatched"]==0,
                        "Unilateral visual change or incomplete measurement")
    return dict(measured=report["evaluated"],passed=report["pass99"],types=report["types"],
                excluded=report["excluded"],rays=report["rays"],byType=result,samples=samples)


def verify(root):
    root=Path(root)
    tests=read(root/"tests.json")
    require(all(int(s[k])==0 for s in tests for k in ("failures","errors","skipped")), "Core tests")
    hashes={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in (root/"poses-v13").glob("*.ph")}
    require(len(hashes)==320, "Missing cache entries")
    jar=next(root.glob("perfecthitbox-*.jar"))
    digest=hashlib.sha256(jar.read_bytes()).hexdigest()
    results=dict(sha=digest,core=sum(int(s["tests"]) for s in tests))
    series={"paired22":(True,True,20),"clientOnly22":(True,False,20),"serverOnly22":(False,True,20),
            "visual22":(True,True,53),"all22":(True,True,320)}
    base=read(root/"paired22/setup.json")
    for folder,(client,server,count) in series.items():
        spec=read(root/folder/"setup.json")
        require(spec["sha"]==digest and spec["profiles"]["poses-v13"]==hashes, "Different jar or cache")
        require(spec["continuous"] and spec["visualNoise"] and len(spec["ids"])==count and
                (spec["visualClient"],spec["visualServer"])==(client,server), "Incorrect mode")
        if count==20:
            require(spec["dispatcher"] and spec["ids"]==base["ids"] and spec["seed"]==base["seed"],
                    "Different controls")
        data=compare(root/folder)
        if count==20:
            require(data["measured"]==20,"Missing control")
            for name in ("minecraft:guardian","minecraft:elder_guardian"):
                row=data["byType"][name]
                require(row["matchedDraws"]==54 and row["maxDisplayError"]==row["unmatched"]==
                        row["maxRawDrift"]==row["repeatChanges"]==0, "Dispatcher disagreement or unstable control")
                if client and server:
                    require(row["correctedPass"]==9 and row["original"]>row["corrected"],"No reproducible improvement")
        results[folder]=data
    with (root/"attack22/results.csv").open() as stream:
        cases=list(csv.DictReader(stream))
    actual=Counter((r["rtt"],r["reach"],r["mode"]) for r in cases)
    expected=Counter((d,r,m) for d in ("0","150") for r in ("3","12","16","20") for m in ("gap","moving","static"))
    require(actual==expected, "Missing or duplicate attack case")
    results["attacks"]={}
    for delay in ("0","150"):
        results["attacks"][delay]={}
        for mode in ("moving","static","gap"):
            group=[r for r in cases if r["rtt"]==delay and r["mode"]==mode]
            require(all(r["kind"]=="minecraft:guardian" and
                        0<=int(r["accepted"])<=int(r["sent"])<=int(r["probes"]) and
                        int(r["sent"])==int(r["accepted"])+int(r["misses"]) for r in group), "Invalid attack counts")
            results["attacks"][delay][mode]=[sum(int(r[k]) for r in group) for k in ("accepted","sent")]
    perf=root/"perf/guardian22"
    settings=read(perf/"setup.json")
    require(settings["sha256"]==digest and settings["visual_sync"] and settings["guardians"] and not settings["debug"],
            "Unexpected perf settings")
    results["fps"]={}
    for i,scene in enumerate(settings["scenes"]):
        scores={}
        for arm in ("off","on"):
            folder=perf/arm
            metrics=read(folder/"metrics.json")[scene]
            values=list(map(int,(folder/f"frames{i}.csv").read_text().splitlines()[1:]))
            require(sum(values)>=settings["seconds"]*1e9 and min(values)>0 and
                    metrics["moving"]==metrics["count"]==int(scene), "Incomplete frame measurement")
            scores[arm]=len(values)*1e9/sum(values)
            require(math.isclose(scores[arm],metrics["fps"]), "Frame time mismatch")
        scores["loss"]=100*(1-scores["on"]/scores["off"])
        scores["aligned"]=int((perf/"on"/f"aligned{i}").read_text())
        results["fps"][scene]=scores
    return results


if __name__=="__main__":
    print(json.dumps(verify(sys.argv[1] if len(sys.argv)>1 else "."),indent=2))
