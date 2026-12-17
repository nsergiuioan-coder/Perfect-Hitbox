"""Verify the alpha.25 archive from raw TCP measurements. Run next to the JAR."""
from pathlib import Path
import json
from audit_pulse import combat, performance, read, require, rows, sha
from audit_visual import compare


def legacy(path):
    baseline=rows(path/"alpha7.csv")
    current=rows(path/"grid.csv")
    require(len(current)==len(baseline)==637 and len({r["id"] for r in current})==91,
            "Incomplete legacy run")
    def stable(row):
        return {key:value for key,value in row.items() if key!="query_ns"}
    return sum(stable(a)!=stable(b) for a,b in zip(baseline,current,strict=True))


def verify(root):
    root=Path(root)
    tests=read(root/"tests.json")
    require(tests and all(int(s[k])==0 for s in tests for k in ("failures","errors","skipped")),
            "Core tests")
    jar=sha(root/"perfecthitbox-0.6.0-alpha.25.jar")
    final=root/"motion25"
    config=read(final/"configuration.json")
    require(config["sha"]==jar and config["visual"] and config["travel"]==1.65,"Combat setup")
    profiles=read(final/"profiles.json")
    for folder,label,n in (("poses-v14","profiles",320),("transitions-v1","transitions",2)):
        files={f.name:sha(f) for f in (root/folder).glob("*.ph")}
        require(len(files)==n and files==read(final/(label+".json")),"Cache hashes")
    live=root/"guard25"
    require(read(live/"settings.json")["sha256"]==jar and read(live/"profiles.json")==profiles,
            "Guard build")
    checks=rows(live/"remote.csv")
    witnessed={r["scenario"] for r in checks if r["witnessed"]=="true" and r["pass"]=="true"}
    require(len(witnessed)==9 and read(live/"summary.json")["passed"]==9 and
            all(r["pass"]=="true" for r in checks if r["witnessed"]=="true"),"Guard failure")
    data=dict(sha=jar,core=sum(int(s["tests"]) for s in tests),guard=9)
    data["motion25"]=combat(final)
    require(read(root/"repeat25/configuration.json")==config,"Different combat configuration")
    data["repeat25"]=combat(root/"repeat25")
    data["perf25"]=performance(root/"perf25")
    require(data["perf25"]["testedBuild"]==jar,"FPS build")
    data["legacyDifferences"]=legacy(root/"legacy91")
    for name,count in (("map25",19),("all25",320),("isolated25",11)):
        path=root/name
        setup=read(path/"setup.json")
        require(setup["sha"]==jar and len(setup["ids"])==count and
                setup["visualClient"] and setup["visualServer"] and setup["continuous"] and
                setup["profiles"]["poses-v14"]==profiles,"Grid configuration")
        if name=="all25":
            require(len(set(setup["ids"]))==320 and
                    sum(t.startswith("minecraft:") for t in setup["ids"])==81,"Unexpected pack")
        if name=="isolated25":
            require(setup["nearOrigin"] and setup["solo"],"Unexpected control settings")
        else:
            require(not setup.get("solo"),"Isolated scene cannot substitute for normal selection")
        result=compare(path)
        data[name]={k:v for k,v in result.items() if k not in ("byType","samples")}
        data[name]["below99"]={k:v for k,v in result["samples"].items() if any(b>7 for a,b in v)}
        data[name]["originalPass"]=sum(r["originalPass"] for r in result["byType"].values())
        if name=="map25":
            data[name]["details"]=result["byType"]
            for i in range(count):
                sample=read(path/f"samples/client{i}.json")
                for pose in sample["poses"]:
                    if pose["displayedVsClick"]==0:continue
                    require(pose.get("firstPassVsClick")==pose.get("secondPassVsClick")==0,
                            "One or more draw passes differ from click geometry")
    return data


if __name__=="__main__":
    print(json.dumps(verify(Path(__file__).parent),indent=2))
