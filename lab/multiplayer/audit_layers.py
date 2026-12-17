"""Verify the alpha.24 archive from raw TCP measurements. Run next to the JAR."""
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
    jar=sha(root/"perfecthitbox-0.6.0-alpha.24.jar")
    final=root/"sweep24"
    config=read(final/"configuration.json")
    require(config["sha"]==jar and config["visual"] and config["travel"]==1.65,"Combat setup")
    profiles=read(final/"profiles.json")
    for folder,label,n in (("poses-v14","profiles",320),("transitions-v1","transitions",2)):
        files={f.name:sha(f) for f in (root/folder).glob("*.ph")}
        require(len(files)==n and files==read(final/(label+".json")),"Cache hashes")
    live=root/"live24"
    require(read(live/"settings.json")["sha256"]==jar and read(live/"profiles.json")==profiles,
            "Guard build")
    checks=rows(live/"remote.csv")
    witnessed={r["scenario"] for r in checks if r["witnessed"]=="true" and r["pass"]=="true"}
    require(len(witnessed)==9 and read(live/"summary.json")["passed"]==9 and
            all(r["pass"]=="true" for r in checks if r["witnessed"]=="true"),"Guard failure")
    data=dict(sha=jar,core=sum(int(s["tests"]) for s in tests),guard=9)
    data["sweep24"]=combat(final)
    data["perf24"]=performance(root/"perf24")
    require(data["perf24"]["testedBuild"]==jar,"FPS build")
    data["legacyDifferences"]=legacy(root/"legacy91")
    for name,count in (("fit24",19),("all24",320),("retry24",6)):
        path=root/name
        setup=read(path/"setup.json")
        require(setup["sha"]==jar and len(setup["ids"])==count and
                setup["visualClient"] and setup["visualServer"] and setup["continuous"] and
                setup["profiles"]["poses-v14"]==profiles,"Grid configuration")
        if name=="all24":
            require(len(set(setup["ids"]))==320 and
                    sum(t.startswith("minecraft:") for t in setup["ids"])==81,"Unexpected pack")
        if name=="retry24":
            blocked={k for k,v in data["all24"]["excluded"].items() if v=="obstruction"}
            require(setup["nearOrigin"] and set(setup["ids"])==blocked,"Unexpected retry")
        result=compare(path)
        data[name]={k:v for k,v in result.items() if k not in ("byType","samples")}
        data[name]["below99"]={k:v for k,v in result["samples"].items() if any(b>7 for a,b in v)}
        data[name]["originalPass"]=sum(r["originalPass"] for r in result["byType"].values())
        if name=="fit24":
            data[name]["details"]=result["byType"]
    return data


if __name__=="__main__":
    print(json.dumps(verify(Path(__file__).parent),indent=2))
