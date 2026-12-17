from pathlib import Path
import csv,sys,json
def audit(root,filter_vanilla=None):
    root=Path(root)
    rows=list(csv.DictReader((root/'rates.csv').open()))
    if filter_vanilla is not None:
        rows=[r for r in rows if r['id'].startswith('minecraft:')==filter_vanilla]
        if not rows:return
    skipped={}
    valid=[]
    for r in rows:
        t=r['id']
        if r.get('error'):
            skipped[t]=r['error'];continue
        s=json.load(open(root/'samples'/('server'+r['index']+'.json')))
        if not s['spawn']['pickable'] or not s['spawn']['attackable']:
            skipped[t]='non-selectable';continue
        if r['blocked']!='0':
            skipped[t]='obstruction';continue
        if r['finalize']!='COMMAND':
            skipped[t]='uninitialized';continue
        if int(r['tp'])+int(r['fn'])==0:
            skipped[t]='no visible intersections';continue
        valid.append(r)
    fp=sum(int(r['fp'])for r in valid)
    fn=sum(int(r['fn'])for r in valid)
    rays=726*len(valid)
    result=dict(requested=len(rows),evaluated=len(valid),pass99=sum(float(r['percent'])>=99 for r in valid),rays=rays,fp=fp,fn=fn,agreement=100*(1-(fp+fn)/rays)if rays else None,excluded=skipped)
    suffix={None:"",True:"-vanilla",False:"-modded"}[filter_vanilla]
    print(root.name+suffix,{k:v for k,v in result.items() if k!='excluded'})
    (root/('evaluated'+suffix+'.json')).write_text(json.dumps(result,indent=2))
if __name__=='__main__':
    for directory in sys.argv[1:]:
        for flag in (None,False,True):audit(directory,flag)
