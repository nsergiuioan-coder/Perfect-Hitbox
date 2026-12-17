"""Audit an extracted alpha.19 verification pack using only Python 3.10+."""
import csv
import hashlib
import json
import sys
from pathlib import Path
from statistics import mean

def read(path):
    return json.loads(path.read_text(encoding="utf-8"))

def rows(path):
    with path.open(encoding="utf-8",newline="") as src:
        return list(csv.DictReader(src))

def verify(ok,reason):
    if not ok:raise ValueError(reason)

def compare_previous(root):
    a=rows(root/"legacy91/alpha7.csv")
    b=rows(root/"legacy91/grid.csv")
    verify(len(a)==len(b)==637 and len({r["id"] for r in a})==91,"Legacy run missing rows")
    def stable(row):
        return {k:v for k,v in row.items() if k!="query_ns"}
    return dict(rows=len(b),changed=sum(stable(x)!=stable(y) for x,y in zip(a,b,strict=True)))

def integrated(path):
    data=rows(path/"link.csv")
    return dict(trials=len(data),sent=sum(r["client"]=="true" for r in data),
        received=sum(r["server"]=="true" for r in data),
        disagreements=sum(r["client"]!=r["server"] for r in data),
        canceled=sum(r["canceled"]=="true" for r in data),
        healthLost=sum(float(r["hpDrop"])>0 for r in data),
        noHealthLossOnAttack=[r["name"] for r in data if r["server"]=="true" and float(r["hpDrop"])<=0])

def combat(folder):
    data=rows(folder/"results.csv")
    result={}
    expected=(folder/"cases").read_text().splitlines()
    verify(len(expected)==len(data),"Incomplete attack table")
    for case,(line,r) in enumerate(zip(expected,data,strict=True)):
        verify(int(r["case"])==case and line==",".join(r[k] for k in ("rtt","reach","kind","mode")),"Unmatched attack case")
        key=r["rtt"]+"ms/"+r["mode"]
        bucket=result.setdefault(key,dict(sent=0,accepted=0,untested=[]))
        for field in ("sent","accepted"):bucket[field]+=int(r[field])
        if not int(r["sent"]):bucket["untested"].append(r["kind"])
    return result

def performance(folder):
    arms=[]
    for label in ("ab19","ba19"):
        folder_arm=folder/label
        trials={}
        for arm in ("off","on"):
            base=folder_arm/arm
            metrics=read(base/"metrics.json")
            for i,scene in enumerate(("32","100","300")):
                frames=rows(base/f"frames{i}.csv")
                actual=len(frames)*1e9/sum(int(r["frame_ns"]) for r in frames)
                verify(abs(actual-metrics[scene]["fps"])<.001,"Mismatched frame statistics")
                verify(metrics[scene]["count"]==int(scene)==metrics[scene]["moving"],"Wrong number of mobs")
            trials[arm]=metrics
        arms.append(trials)
    result={}
    for scene in ("32","100","300"):
        def avg(metric,arm):
            return mean(t[arm][scene][metric] for t in arms)
        off,on=avg("fps","off"),avg("fps","on")
        result[scene]=dict(off=off,on=on,lossPct=100*(1-on/off),
            individualLossPct=[100*(1-t["on"][scene]["fps"]/t["off"][scene]["fps"]) for t in arms],
            msptOff=avg("mspt","off"),msptOn=avg("mspt","on"),tps=avg("tps","on"))
    return result

def audit(root):
    from evaluate import audit as evaluate
    from controls import evaluate as control
    for group in ("continuous320","import4","repeat"):
        for subset in (None,True,False):evaluate(root/group,subset)
        control(root/group)
    checks=read(root/"continuous320/setup.json")
    verify(checks["sha"]==(root/"SHA256.txt").read_text().split()[0],"JAR digest mismatch")
    cache=root/"poses-v11"
    hashes={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in cache.glob("*.ph")}
    verify(len(hashes)==320 and hashes==checks["profiles"]["poses-v11"],"Cache hash mismatch")
    imports={p.name:hashlib.sha256(p.read_bytes()).hexdigest() for p in (root/"import4/imported").glob("*.ph")}
    verify(len(imports)==4 and set(imports)==set(read(root/"import4/omitted.json")),"Incomplete imports")
    verify(all(hashes[name]==digest for name,digest in imports.items()),"Import differs from initial profile")
    tests=read(root/"tests.json")
    result=dict(profiles=len(hashes),imports=len(imports),tests={k:sum(int(r[k]) for r in tests)
        for k in ("tests","errors","failures","skipped")},legacy=compare_previous(root),
        integrated={g:integrated(root/"integrated"/g) for g in ("vanilla","pack")},
        combat={g:combat(root/g) for g in ("cow","learned")},guard=read(root/"live/summary.json"),
        performance=performance(root/"perf"))
    report=json.dumps(result,indent=2)
    print(report)
    (root/"audit.json").write_text(report)

if __name__=="__main__":
    audit(Path(sys.argv[1]) if len(sys.argv)>1 else Path.cwd())
