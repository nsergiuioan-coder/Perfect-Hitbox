"""Filter diagnostics to rows that reproduce all six observed server masks."""
import csv, io, json, subprocess, sys, tempfile, time
from pathlib import Path
from collections import defaultdict

root, cache, manifest, jar = map(Path, sys.argv[1:5])
start=time.monotonic()
def rows(path):
    with path.open(newline="") as stream:
        return list(csv.DictReader(stream))
def sample(side,index):
    return json.loads((root/"samples"/f"{side}{index}.json").read_text())

profiles={x["type"]:x for x in rows(manifest)}
data=[]
for r in rows(root/"rates.csv"):
    if r.get("error") or r["blocked"]!="0" or r["finalize"]!="COMMAND":continue
    if not int(r["tp"])+int(r["fn"]) or float(r["percent"])>=99:continue
    name,index=r["id"],r["index"]
    s,c=sample("server",index),sample("client",index)
    if not (s["spawn"]["pickable"] and s["spawn"]["attackable"]):continue
    meta=profiles[name]
    flag=meta["selector"]
    step=s["poses"][1]["before"]["tick"]-s["poses"][0]["before"]["tick"]
    for a,b in zip(s["poses"],c["poses"],strict=True):
        m=a["before"]
        alt=m["baby"] if flag=="255" else m["synced"].get(flag,False)
        if 256<=int(flag)<=510:alt=bool(m["synced"].get(str(int(flag)-256),0)&1)
        if flag=="511":alt=m.get("equipmentKey",0)
        data.append([index,name,a["pose"],meta["file"],alt,m["entity"],m["tick"],m["width"],m["height"],
                     m["body"],m["head"],m["pitch"],a["reach"],a["mask"],b["mask"],step])
with tempfile.TemporaryDirectory() as tmp:
    source=Path(__file__).with_name("ReplayGrid.java")
    subprocess.run(["javac","-proc:none","-cp",str(jar),"-d",tmp,str(source)],check=True)
    import os
    result=subprocess.run(["java","-cp",tmp+os.pathsep+str(jar),"ReplayGrid",str(cache)],
        input="".join("\t".join(map(str,row))+"\n" for row in data),capture_output=True,text=True)
    if result.returncode:raise RuntimeError(result.stderr)
(root/"replay.csv").write_text(result.stdout)
groups=defaultdict(list)
for row in csv.DictReader(io.StringIO(result.stdout)):groups[row["index"]].append(row)
valid=0
for group in groups.values():
    name=group[0]["id"]
    delta=sum(int(x["replay_delta"])for x in group)
    if delta or len(group)!=6:
        print(name,"excluded, mismatch",delta)
        continue
    valid+=1
    counts={k:sum(int(x[k])for x in group) for k in list(group[0])[4:]}
    print(name,counts["observed"],{k:v for k,v in counts.items() if v<counts["observed"]})
print("Exact replays",valid,"of",len(groups),"in",round(time.monotonic()-start,2),"seconds including compilation.")
