"""Audit one or more dedicated-server grids from both saved masks."""
from collections import Counter, defaultdict
from pathlib import Path
import csv, sys, json

def audit(root,filter_vanilla=None):
    root=Path(root)
    with (root/'rates.csv').open() as stream:
        rows=list(csv.DictReader(stream))
    config=json.loads((root/'setup.json').read_text())
    if [r['id'] for r in rows]!=config['ids'] or [int(r['index']) for r in rows]!=list(range(len(rows))):
        raise ValueError('Missing, reordered or duplicate sample index')
    if filter_vanilla is not None:
        rows=[r for r in rows if r['id'].startswith('minecraft:')==filter_vanilla]
        if not rows:return
    skipped={}
    valid=[]
    counts=Counter(r['id'] for r in rows)
    per_type=defaultdict(list)
    for r in rows:
        t=r['id']
        index=r['index']
        label=t if counts[t]==1 else t+'#'+index
        if r.get('error'):
            skipped[label]=r['error'];continue
        def read(side):
            return json.loads((root/'samples'/(side+index+'.json')).read_text())
        s,c=read('server'),read('client')
        if not s['spawn']['pickable'] or not s['spawn']['attackable']:
            skipped[label]='non-selectable';continue
        if r['blocked']!='0':
            skipped[label]='obstruction';continue
        if r['finalize']!='COMMAND':
            skipped[label]='uninitialized';continue
        if s['id']!=t or c['id']!=t or s['spawn']['uuid']!=c['received']['uuid']:
            raise ValueError('Inconsistent identity for '+label)
        if len(s['poses'])!=6 or len(c['poses'])!=6:
            raise ValueError('Incomplete pose series for '+label)
        pairs=Counter()
        center=config.get('gridCenter')
        if config.get('nearOrigin') and (not center or center[::2]!=[.5,.5]):
            raise ValueError('Invalid near-origin sample for '+label)
        for i,(a,b) in enumerate(zip(s['poses'],c['poses'],strict=True)):
            if center is not None and any([frame['before'][key] for key in ('x','y','z')]!=center for frame in (a,b)):
                raise ValueError('Position changed for '+label)
            if a['pose']!=i or b['pose']!=i or a['reach']!=b['reach'] or a['other']:
                raise ValueError('Invalid pose for '+label)
            if any(len(x)!=121 or set(x)-{'0','1'} for x in (a['mask'],b['mask'])):
                raise ValueError('Invalid mask for '+label)
            pairs.update(zip(a['mask'],b['mask']))
        scores=dict(tp=pairs['1','1'],fp=pairs['1','0'],fn=pairs['0','1'],tn=pairs['0','0'])
        if any(int(r[k])!=v for k,v in scores.items()):
            raise ValueError('Totals disagree with masks for '+label)
        if scores['tp']+scores['fn']==0:
            skipped[label]='no visible intersections';continue
        valid.append(scores)
        per_type[t].append(dict(index=int(index),errors=scores['fp']+scores['fn']))
    fp=sum(r['fp'] for r in valid)
    fn=sum(r['fn'] for r in valid)
    rays=726*len(valid)
    result=dict(requested=len(rows),evaluated=len(valid),pass99=sum((r['fp']+r['fn'])*100<=726 for r in valid),
        rays=rays,fp=fp,fn=fn,agreement=100*(1-(fp+fn)/rays)if rays else None,excluded=skipped,
        types=len(counts),everySamplePasses=sum(len(per_type[t])==n and all(v['errors']*100<=726 for v in per_type[t])
            for t,n in counts.items()),samples=per_type)
    suffix={None:"",True:"-vanilla",False:"-modded"}[filter_vanilla]
    print(root.name+suffix,{k:v for k,v in result.items() if k not in ('excluded','samples')})
    (root/('evaluated'+suffix+'.json')).write_text(json.dumps(result,indent=2))
if __name__=='__main__':
    for directory in sys.argv[1:]:
        for flag in (None,False,True):audit(directory,flag)
