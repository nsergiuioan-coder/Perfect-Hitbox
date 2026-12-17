"""Evaluate alternate profiles against the base on identical server actors."""
import csv, json, sys
from pathlib import Path

def evaluate(folder):
    root=Path(folder)
    rows=[]
    for r in csv.DictReader((root/'rates.csv').open()):
        if r.get('error') or r['blocked']!='0' or r['finalize']!='COMMAND':continue
        if not int(r['tp'])+int(r['fn']):continue
        def read(side):
            return json.loads((root/'samples'/f"{side}{r['index']}.json").read_text())
        s,c=read("server"),read("client")
        if not s['spawn']['pickable'] or not s['spawn']['attackable']:continue
        if len(s['poses'])!=6 or any(p.get("baseOther")!=0 for p in s["poses"]):continue
        masks=[(a["baseMask"],a["mask"],b["mask"]) for a,b in zip(s["poses"],c["poses"],strict=True)]
        if any(len(part)!=121 for group in masks for part in group):raise ValueError("Incomplete rays")
        base,active=[sum(x!=y for m in masks for x,y in zip(m[i],m[2])) for i in [0,1]]
        if active!=int(r['fp'])+int(r['fn']):raise ValueError("Mismatched rates")
        rows.append((r['index'],r['id'],base,active))
    with (root/"controls.csv").open("w",newline="")as output:
        writer=csv.writer(output)
        writer.writerow(["index","type","base_errors","active_errors"])
        writer.writerows(rows)
    print(root.name,len(rows),"comparable pairs",sum(x[2]for x in rows),"->",sum(x[3]for x in rows))
    for _,name,a,b in rows:
        if a!=b:print(name,a,"->",b)
if __name__=="__main__":
    for directory in sys.argv[1:]:evaluate(directory)
