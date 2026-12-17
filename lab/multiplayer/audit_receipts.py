"""Audit the alpha.26 measurements from the extracted verification archive."""
import json
from pathlib import Path
from audit_pulse import combat, performance, read, require, rows, sha
from audit_visual import compare
from integrated import summarize
from audit_dynamics import legacy


def profiles(folder):
    return {f.name:sha(f) for f in folder.glob("*.ph")}


def grid(folder, digest, expected):
    config=read(folder/"setup.json")
    require(config["sha"]==digest and config["profiles"]["poses-v14"]==expected, "Wrong grid inputs")
    require(config["visualClient"] and config["visualServer"] and config["visualNoise"], "Visual flags")
    audit=compare(folder)
    return dict(measured=audit["measured"], passed=audit["passed"], excluded=audit["excluded"],
                rays=audit["rays"], originalPass=sum(r["originalPass"] for r in audit["byType"].values()),
                failures={k:r["corrected"] for k,r in audit["byType"].items() if not r["correctedPass"]},
                originalErrors=sum(r["original"] for r in audit["byType"].values()),
                errors=sum(r["corrected"] for r in audit["byType"].values()))


def series(folder):
    # Preserve the strict audit for comparable runs. Keep incomplete runs
    # visible in the report, separate from validated full-activation pairs.
    counts=[int((folder/"on"/f"dynamic{i}").read_text()) for i in range(2)]
    if counts==[32,100]:
        return dict(performance(folder),complete=True)
    setup=read(folder/"setup.json")
    require(setup["scenes"]==["32","100"] and setup["guardians"] and
            setup["visual_sync"] and not setup["debug"],"Unexpected partial setup")
    result=dict(testedBuild=setup["sha256"],complete=False)
    for i,k in enumerate(setup["scenes"]):
        require(0<=counts[i]<=int(k),"Invalid activation count")
        record=dict(pulseSessions=counts[i])
        for arm in ("off","on"):
            samples=list(map(int,(folder/arm/f"frames{i}.csv").read_text().splitlines()[1:]))
            require(min(samples)>0 and sum(samples)>=setup["seconds"]*1e9,"Truncated run")
            record[arm]=len(samples)*1e9/sum(samples)
        record["lossPercent"]=100*(1-record["on"]/record["off"])
        result[k]=record
    return result


def verify(root):
    root=Path(root)
    jar=root/"perfecthitbox-0.6.0-alpha.26.jar"
    digest=sha(jar)
    require((root/"SHA256.txt").read_text().split()==[digest,jar.name],"Wrong product")
    prior="fd46cc0ad9c6a2db3b391a9ef1ce48df828c1c5a4daeed246e4df4085d43d7f9"
    tests=read(root/"tests.json")
    require(all(int(s[k])==0 for s in tests for k in ("failures","errors","skipped")), "Core tests")
    data=dict(sha=digest,core=sum(int(s["tests"]) for s in tests))
    cache=profiles(root/"poses-v14")
    require(len(cache)==320,"Incomplete profile cache")
    for label in ("adaptive26","clock26"):
        base=root/label
        build=read(base/"setup.json")["sha"]
        require(build==(digest if label=="clock26" else prior),"Wrong build for import test")
        regenerated=profiles(base/"imported")
        require(set(regenerated)==set(read(base/"omitted.json"))==set((root/"missing26.txt").read_text().split())
                and len(regenerated)==11 and set(regenerated)<=set(cache),"Missing generated profiles")
        data[label]=grid(base,build,cache)
        data[label]["sha"]=build
    rebuilt=cache|regenerated
    data["legacyDifferences"]=legacy(root/"legacy91")
    for run,n in (("restart26",11),("same26",11),("all26",320),("isolated26",11)):
        require(len(read(root/run/"setup.json")["ids"])==n,"Incomplete grid")
        data[run]=grid(root/run,digest,rebuilt)
        require(not (root/run/"omitted.json").exists(),"Unexpected import on restart")
    for run in ("clock26","same26","restart26"):
        require(read(root/run/"setup.json")["ids"]==(root/"import26.txt").read_text().splitlines(), "Import panel")
    require(read(root/"isolated26/setup.json")["solo"] and not read(root/"all26/setup.json")["solo"], "Isolation")
    live=root/"guard26"
    require(read(live/"settings.json")["sha256"]==digest and read(live/"profiles.json")==cache,"Guard inputs")
    checks=rows(live/"remote.csv")
    require(len({r["scenario"] for r in checks if r["witnessed"]=="true"})==9 and
            read(live/"summary.json")["passed"]==9 and
            all(r["pass"]=="true" for r in checks if r["witnessed"]=="true"),"Guard failure")
    data["guard"]=9
    for label in ("final26","combat26"):
        folder=root/label
        setup=read(folder/"configuration.json")
        require(setup["sha"]==(digest if label=="combat26" else prior) and setup["visual"] and setup["travel"]==1.65,
                "Combat setup")
        require(read(folder/"profiles.json")==cache and
                read(folder/"transitions.json")==profiles(root/"transitions-v1"),"Combat caches")
        data[label]=combat(folder)
        data[label]["sha"]=setup["sha"]
    for label in ("rotation26","reverse26","fps26","confirm26"):
        folder=root/label
        stats=series(folder)
        require(stats["testedBuild"]==(digest if label in ("fps26","confirm26") else prior),"Performance setup")
        for i,k in enumerate(("32","100")):
            calls,hits=map(int,(folder/"on"/f"rotations{i}").read_text().split(","))
            require(0<hits<=calls,"Rotation reuse")
            stats[k]["rotationsReused"]=hits
        data[label]=stats
    require(not data["fps26"]["complete"] and data["fps26"]["100"]["pulseSessions"]==99,
            "The incomplete pair must remain separate")
    single=root/"integrated26"
    require(read(single/"cache.json")==cache, "Integrated cache")
    for mode,n in (("probes",16),("vanilla",200),("pack",232)):
        folder=single/mode
        require(read(folder/"config.json")["sha256"]==digest and
                read(folder/"mods.json")["perfecthitbox.jar"]==digest, "Integrated version")
        records=rows(folder/"link.csv")
        stats=summarize(mode,records)
        require(len(records)==n and stats==read(folder/"summary.json"),"Integrated counts")
        data[mode]=stats
    return data


if __name__=="__main__":
    print(json.dumps(verify("."),indent=2))
