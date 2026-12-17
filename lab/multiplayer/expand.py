"""Report inverse-scaled melee and AABB probes for the same actor and pose."""
import json,sys,csv
from pathlib import Path
from collections import Counter
root=Path(sys.argv[1])
setup=json.loads((root/'setup.json').read_text())
rows=[]
excluded={}
eligible=[]
rates=list(csv.DictReader((root/'rates.csv').open(encoding='utf-8')))
def sample(n,i):
    return json.loads((root/'samples'/f'{n}{i}.json').read_text())
for i,name in enumerate(setup['ids']):
    s=sample('server',i)
    r=rates[i]
    if r.get('error') or not s['spawn']['pickable'] or not s['spawn']['attackable'] or r['blocked']!='0' or s['finalize']!='COMMAND':
        excluded[i]=[name,r.get('error') or ('obstruction' if r['blocked']!='0' else 'spawn or selection')]
        continue
    c=sample('client',i)
    if not any('1' in x['mask'] for x in c['poses']):
        excluded[i]=[name,'no visible intersections']
        continue
    eligible.append(i)
    assert len(s['poses'])==len(c['poses'])==6
    for a,b in zip(s['poses'],c['poses']):
        assert a['before']['uuid']==b['before']['uuid'] and not a['other']
        assert a['expand0']==a['mask'] and a['native0']==a['box']
        assert a['pose']==b['pose'] and a['eye0']==b['eye0'] and a['eye120']==b['eye120']
        for k in ('expand','native'):
            for delta in (0,2,5,10):
                assert len(a[k+str(delta)])==len(b['mask'])==121
                d=Counter(x+y for x,y in zip(b['mask'],a[k+str(delta)]))
                rows.append(dict(index=i,id=name,pose=a['pose'],method=k,increase=delta,fp=d['01'],fn=d['10'],tp=d['11'],tn=d['00']))
with (root/'expansion.csv').open('w',newline='')as f:
    w=csv.DictWriter(f,fieldnames=rows[0]);w.writeheader();w.writerows(rows)
summary={'excluded':excluded,'eligible':len(eligible),'probes':[]}
print('Eligible',len(eligible),'of',len(rates),'Exclusions',excluded)
for k in ('expand','native'):
    for delta in (0,2,5,10):
        group=[r for r in rows if r['method']==k and r['increase']==delta]
        fp,fn=[sum(r[col]for r in group)for col in ('fp','fn')]
        errors=Counter()
        for r in group:errors[r['index']]+=r['fp']+r['fn']
        if delta==0:baseline=errors
        report=dict(method=k,increase=delta,fp=fp,fn=fn,rays=121*len(group),
                agreement=round(100*(1-(fp+fn)/(121*len(group))),4),
                pass99=sum(errors[i]<=7 for i in eligible),improved=sum(errors[i]<baseline[i] for i in eligible),
                worse=sum(errors[i]>baseline[i] for i in eligible))
        summary['probes'].append(report)
        print(report)
(root/'expansion.json').write_text(json.dumps(summary,indent=2),encoding='utf-8')
