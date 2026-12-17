"""Filter diagnostics to rows that reproduce all six observed server masks."""
import struct, csv, io, json, subprocess, sys, tempfile, time
from pathlib import Path
from collections import defaultdict

root, cache, manifest, jar = map(Path, sys.argv[1:5])
start=time.monotonic()
def rows(path):
    with path.open(newline="") as stream:
        return list(csv.DictReader(stream))
def sample(side,index):
    return json.loads((root/"samples"/f"{side}{index}.json").read_text())

def choose(meta,m):
    fields=m["synced"]
    selectors=meta.get("selectors","").split("|")
    keys=meta.get("statekeys","").split("|")
    shifted=bool(int(fields.get("0",0))&2)
    def priority(i):
        selector=int(selectors[i] or 0)
        return 0 if selector>=1536 else 1 if selector==1280 else 2
    order=sorted(range(len(selectors)),key=priority)
    for i in order:
        selector,key=selectors[i],keys[i]
        if not selector:continue
        flag=int(selector)
        if flag==255:active=m["baby"]
        elif flag<255:active=fields.get(selector) is True
        elif flag<=510:active=fields.get(str(flag-256),0)&1
        elif flag==511:active=m.get("equipmentKey")==int(key)
        elif flag<768:active=fields.get(str(flag-512)) is False
        elif flag<1024:active=(fields.get(str(flag-768),0)&255)==1
        elif flag==1280:active=shifted
        elif flag==1283:active=m["baby"] and bool(fields.get("15",0)&1)
        elif flag==1282:active=bool(fields.get("15",0)&1)
        elif flag==1281:active=struct.unpack(">q",struct.pack(">ff",m["width"],m["height"]))[0]==int(key)
        else:
            if flag>=1536 and not shifted:continue
            name=fields.get(str(flag-(1536 if flag>=1536 else 1024)),"")
            value=0xcbf29ce484222325
            for char in name:value=((value^ord(char))*0x100000001b3)&0xffffffffffffffff
            active=name and (value or 1)==(int(key)&0xffffffffffffffff)
        if active:return i
    return -1

profiles={x["type"]:x for x in rows(manifest)}
data=[]
for r in rows(root/"rates.csv"):
    if r.get("error") or r["blocked"]!="0" or r["finalize"]!="COMMAND":continue
    if not int(r["tp"])+int(r["fn"]) or float(r["percent"])>=99:continue
    name,index=r["id"],r["index"]
    s,c=sample("server",index),sample("client",index)
    if not (s["spawn"]["pickable"] and s["spawn"]["attackable"]):continue
    meta=profiles[name]
    step=s["poses"][1]["before"]["tick"]-s["poses"][0]["before"]["tick"]
    for a,b in zip(s["poses"],c["poses"],strict=True):
        m=a["before"]
        alt=choose(meta,m)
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
