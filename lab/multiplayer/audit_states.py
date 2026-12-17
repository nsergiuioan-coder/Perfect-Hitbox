"""Audit the alpha.27 test archive on Python 3.11+. No Minecraft installation needed."""
from collections import Counter
import json
from pathlib import Path
from audit_pulse import read, rows, sha, require
from audit_dynamics import legacy
from audit_receipts import profiles, series
from audit_visual import compare
from integrated import summarize


def grid(folder,digest,cache,manifest,solo):
    cfg=read(folder/"setup.json")
    require(cfg["sha"]==digest and cfg["profiles"]["poses-v15"]==cache,"Grid inputs")
    require(cfg["ids"]==manifest and cfg["solo"]==solo and cfg["continuous"] and
            cfg["control"] and cfg["visualClient"] and cfg["visualServer"] and cfg["visualNoise"],"Grid settings")
    report=compare(folder)
    by=report["byType"]
    require(report["rays"]==726*report["measured"],"Unexpected ray count")
    return dict(measured=report["measured"],passed=report["passed"],excluded=report["excluded"],
                rays=report["rays"],originalPass=sum(r["originalPass"] for r in by.values()),
                failedSamples={k:e for k,e in report["samples"].items() if any(s[1]>7 for s in e)},
                rawErrors=sum(r["original"] for r in by.values()),
                errors=sum(r["corrected"] for r in by.values()),
                maxShift=max(r["maxDisplacement"] for r in by.values()),
                displayComparisons=sum(r["matchedDraws"] for r in by.values()),
                displayMissing=sum(r["unmatchedDraws"] for r in by.values()),
                displayError=max(r["maxDisplayError"] for r in by.values()))


def attacks(folder,digest,cache,transitions):
    setup=read(folder/"configuration.json")
    require(setup["sha"]==digest and setup["visual"] and setup["travel"]==1.65,"Combat setup")
    require(read(folder/"profiles.json")==cache and read(folder/"transitions.json")==transitions,"Combat cache")
    events=rows(folder/"results.csv")
    cases=(folder/"cases").read_text().splitlines()
    report={}
    for i,(r,case) in enumerate(zip(events,cases,strict=True)):
        require(case==",".join(r[k] for k in ("rtt","reach","kind","mode")) and
                int(r["case"])==i and r["kind"]=="minecraft:guardian","Combat case")
        counts=report.setdefault(r["rtt"],{}).setdefault(r["mode"],Counter())
        a,s,m,p=[int(r[k]) for k in ("accepted","sent","misses","probes")]
        require(0<=a<=s<=p and a+m==s,"Invalid attack count")
        counts.update(accepted=a,sent=s,probes=p)
    require(Counter((r["rtt"],r["reach"],r["mode"]) for r in events)==
            Counter((delay,reach,mode) for delay in ("0","30","60","100","150","250")
                    for reach in ("3","12","16","20") for mode in ("moving","static","gap")),"Missing cases")
    return report


def verify(root):
    root=Path(root)
    jar=root/"perfecthitbox-0.6.0-alpha.27.jar"
    digest=sha(jar)
    require((root/"SHA256.txt").read_text().split()==[digest,jar.name],"Wrong product")
    tests=read(root/"tests.json")
    require(tests and all(int(s[k])==0 for s in tests for k in ("failures","errors","skipped")),"Core tests")
    data=dict(sha=digest,core=sum(int(s["tests"]) for s in tests))
    cache=profiles(root/"poses-v15")
    transitions=profiles(root/"transitions-v1")
    require(len(cache)==320 and len(transitions)==2,"Missing inputs")
    require({r["file"] for r in rows(root/"manifest.csv")}==set(cache),"Profile filenames")
    data["legacyDifferences"]=legacy(root/"legacy91")
    def ids(name):
        return (root/name).read_text(encoding="utf-8-sig").splitlines()
    full=ids("continuous32020.txt")
    require(len(full)==len(set(full))==320 and sum(t.startswith("minecraft:") for t in full)==81,"Coverage")
    data["all27"]=grid(root/"all27",digest,cache,full,False)
    data["panel27"]=grid(root/"panel27",digest,cache,ids("panel27.txt"),True)
    data["isolated27"]=grid(root/"isolated27",digest,cache,ids("isolated25.txt"),True)
    partial=root/"import27"
    require(read(partial/"setup.json")["sha"]==digest and
            set(read(partial/"omitted.json"))==set(ids("missingPanel27.txt")),"Partial trial setup")
    data["import27"]=dict(regenerated=len(profiles(partial/"imported")),requested=12)
    base=root/"fresh27"
    rebuilt=profiles(base/"imported")
    require(set(rebuilt)==set(read(base/"omitted.json"))==set(ids("missingPanel27.txt"))
            and len(rebuilt)==12 and set(rebuilt)<=set(cache),"Imported profiles")
    data["fresh27"]=grid(base,digest,cache,ids("import27.txt"),True)
    require(not (root/"restart27/omitted.json").exists(),"Unexpected import on restart")
    data["restart27"]=grid(root/"restart27",digest,cache|rebuilt,ids("import27.txt"),True)
    for label in ("fresh27","restart27"):
        equipment=read(root/label/"setup.json")["equipment"]
        require(set(equipment)=={"0","1","3"},"Equipment cases")
        for index,entry in equipment.items():
            sample=read(root/label/"samples"/f"server{index}.json")
            require(sample["equipmentReplay"]==entry["spawnNbt"],"Equipment mismatch")
    for label in ("fps27","reverse27"):
        folder=root/label
        perf=series(folder)
        require(perf["testedBuild"]==digest,"FPS product")
        for i,k in enumerate(("32","100")):
            counters=list(map(int,(folder/"on"/f"scratch{i}").read_text().split(",")))
            require(len(counters)==5 and min(counters)>=0,"Performance telemetry")
            perf[k]["cumulativeScratch"]=counters
        data[label]=perf
    data["combat27"]=attacks(root/"combat27",digest,cache,transitions)
    live=root/"guard27"
    require(read(live/"settings.json")["sha256"]==digest and read(live/"profiles.json")==cache,"Guard inputs")
    checks=rows(live/"remote.csv")
    data["guard"]=read(live/"summary.json")
    require(len({r["scenario"] for r in checks})==9,"Guard episodes")
    solo=root/"soloGuard27"
    require(read(solo/"settings.json")["sha256"]==digest and read(solo/"profiles.json")==cache,"Solo guard inputs")
    data["soloGuard"]=read(solo/"summary.json")
    verified=rows(solo/"remote.csv")
    require(len({r["scenario"] for r in verified if r["witnessed"]=="true"})==9 and
            all(r["pass"]=="true" for r in verified if r["witnessed"]=="true") and
            data["soloGuard"]["passed"]==9 and not data["soloGuard"]["unexpected_hits"],"Security control")
    single=root/"integrated27"
    require(read(single/"cache.json")==cache,"Integrated cache")
    for mode,n in (("probes",16),("vanilla",200),("pack",232)):
        folder=single/mode
        require(read(folder/"config.json")["sha256"]==digest and
                read(folder/"mods.json")["perfecthitbox.jar"]==digest,"Integrated version")
        records=rows(folder/"link.csv")
        stats=summarize(mode,records)
        require(len(records)==n and stats==read(folder/"summary.json"),"Integrated counts")
        data[mode]=stats
    return data


if __name__=="__main__":
    print(json.dumps(verify("."),indent=2))
