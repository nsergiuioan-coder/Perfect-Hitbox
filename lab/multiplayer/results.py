import csv
import json
from statistics import mean, median
from pathlib import Path


def save(path,data):
    path.write_text(json.dumps(data,indent=2)+"\n",encoding="utf-8")


def precision(out,cases):
    with (out/"results.csv").open(newline="") as src:
        rows=list(csv.DictReader(src))
    if len(rows)!=len(cases):
        raise ValueError("Incomplete accuracy series")
    groups={}
    for i,r in enumerate(rows):
        if int(r["case"])!=i or ",".join(r[k] for k in ("rtt","reach","kind","mode"))!=cases[i]:
            raise ValueError("Unexpected scenario")
        key=r["rtt"]+"ms/"+r["mode"]
        bucket=groups.setdefault(key,dict(sent=0,accepted=0,probes=0))
        for k in bucket:
            bucket[k]+=int(r[k])
    for key,v in groups.items():
        v["accepted_fraction"]=v["accepted"]/v["sent"] if v["sent"] else None
        print(key,v,flush=True)
    save(out/"summary.json",groups)


def p99(values):
    series=sorted(values)
    position=.99*(len(series)-1)
    lower=int(position)
    return series[lower]+(series[min(lower+1,len(series)-1)]-series[lower])*(position-lower)


def collect(a,out):
    stats={}
    for index,name in enumerate(a.scenes):
        def read(key):
            with (out/f"{key}{index}.csv").open(newline="") as src:
                return list(csv.DictReader(src))
        frames=[int(r["frame_ns"]) for r in read("frames")]
        clicks=[int(r["click_ns"]) for r in read("clicks")]
        ticks=read("ticks")
        active=[int(r["active_ns"]) for r in ticks]
        interval=[int(r["interval_ns"]) for r in ticks]
        body=[int(r["tick_ns"]) for r in ticks]
        attempts,sent,wrong,moving,count,clientticks=map(int,(out/f"done{index}").read_text().split(","))
        accepted,serverwrong=map(int,(out/f"events{index}").read_text().split(","))
        if not (len(frames)>1 and min(frames)>0 and sum(frames)>=a.seconds*1e9 and
                len(ticks)>=10 and min(active+interval+body)>0 and attempts==len(clicks)>0 and
                wrong==serverwrong==0 and 0<=accepted<=sent<=attempts and moving==count):
            raise RuntimeError(f"Unmatched scene {name}, inspect {out}")
        if not a.boss and sent==0:raise RuntimeError("No focus attacks were sent")
        v=dict(count=count,moving=moving,frames=len(frames),client_ticks=clientticks,
            fps=1e9/mean(frames),frame99_ms=p99(frames)/1e6,
            server_ticks=len(ticks),tps=1e9/mean(interval),
            mspt=mean(active)/1e6,mspt99=p99(active)/1e6,
            tick_body_ms=mean(body)/1e6,click_us=median(clicks)/1e3,
            attempts=attempts,sent=sent,accepted=accepted)
        stats[name]=v
        print(out.name,name,v,flush=True)
    save(out/"metrics.json",stats)
    return stats


def compare(a,stats):
    for key in ("game-mods.json","client-mods.json"):
        variants=json.loads((a.out/"on"/key).read_text())
        if variants.pop(a.jar.name)!=a.digest or variants!=json.loads((a.out/"off"/key).read_text()):
            raise ValueError("Unmatched fixtures")
    comparison={}
    for scene in a.scenes:
        off,on=stats["off"][scene],stats["on"][scene]
        row=dict(fps_off=off["fps"],fps_on=on["fps"],fps_loss_pct=100*(1-on["fps"]/off["fps"]),
                 mspt_off=off["mspt"],mspt_on=on["mspt"],mspt_delta=on["mspt"]-off["mspt"],
                 tps_off=off["tps"],tps_on=on["tps"],sent_off=off["sent"],sent_on=on["sent"],
                 accepted_off=off["accepted"],accepted_on=on["accepted"])
        comparison[scene]=row
        print("A/B",scene,row,flush=True)
    save(a.out/"comparison.json",comparison)
