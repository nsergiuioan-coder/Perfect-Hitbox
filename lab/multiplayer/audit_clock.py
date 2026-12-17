"""Audit isolated network results and their calibration files, without launching Minecraft."""
from pathlib import Path
import hashlib
import json
import sys
from audit_release import combat, read, verify

def digest(file):
    return hashlib.sha256(file.read_bytes()).hexdigest()

def inspect(root):
    sha, name = (root/'SHA256.txt').read_text().split()
    if (root/name).is_file():
        verify(digest(root/name)==sha, "JAR hash differs from the measured build")
    result={}
    for folder in ('poses-v12','transitions-v1'):
        hashes={f.name:digest(f) for f in (root/folder).glob("*.ph")}
        expected=320 if folder=='poses-v12' else 4
        verify(len(hashes)==expected,"Missing cache entries")
        for group in ('cow','learned') if expected==320 else ('learned',):
            file='profiles.json' if expected==320 else 'transitions.json'
            verify(hashes==read(root/group/file),"A profile differs from its combat run")
        result[folder]=len(hashes)
    for group in ('cow','learned'):
        stats=combat(root/group)
        totals={}
        for key,bucket in stats.items():
            verify(0<=bucket['accepted']<=bucket['sent'],"Inconsistent accepted count")
            category='negative' if key.endswith('/gap') else 'positive'
            pair=totals.setdefault(category,dict(sent=0,accepted=0))
            for field in pair:
                pair[field]+=bucket[field]
        result[group]=dict(cases=stats,totals=totals)
    result["live"]=read(root/"live/summary.json")
    tests=read(root/"tests.json")
    result["core"]={k:sum(int(r[k]) for r in tests) for k in ("tests","errors","failures","skipped")}
    return result

if __name__=="__main__":
    path=Path(sys.argv[1]) if len(sys.argv)>1 else Path.cwd()
    report=json.dumps(inspect(path),indent=2)
    print(report)
    (path/"clock-audit.json").write_text(report+"\n")
