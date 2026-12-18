"""Dedicated TCP comparison of the same spawned entity at six prescribed poses."""
import argparse, concurrent.futures, csv, gzip, hashlib, json, os, shutil, socket, struct, tempfile
from pathlib import Path
from zipfile import ZipFile
from collections import Counter
from launch import Launch, HERE
from run import cache_generation, generation_option
from hidden import hidden

cli=argparse.ArgumentParser(description=__doc__)
cli.add_argument("--hidden",action="store_true",required=True)
cli.add_argument("--replay-age",action="store_true",help="Reapply the recorded baby flag with equipment on restart")
cli.add_argument("--equipment",type=Path,help="JSON mapping zero-based case index to a server sample path or {id,spawnNbt}. Only HandItems, ArmorItems and optional LeftHanded are copied after COMMAND.")
for key in ("jar","mods","cache","out","launch"):
    cli.add_argument("--"+key,type=Path,required=True)
cli.add_argument("--runtime-log",type=Path)
cli.add_argument("--manifest",type=Path,help="Text file with one entity ID per line")
cli.add_argument("--expand",action="store_true")
cli.add_argument("--continuous",action="store_true",help="Render all simulated ticks 1..42, measuring every seventh tick")
cli.add_argument("--solo",action="store_true",help="Temporarily hide other mobs during the server grid, solely for isolated shape comparisons")
cli.add_argument("--control",action="store_true",help="Also measure the base profile on the identical actor (alpha.17+)")
cli.add_argument("--near-origin",action="store_true",help="Center the grid at x=z=0.5 instead of the GameTest anchor, preserving height")
cli.add_argument("--dispatcher",action="store_true",help="Compare world renderer to CPU capture once per pose")
visual=cli.add_mutually_exclusive_group()
visual.add_argument("--visual-sync",action="store_true",help="Enable visual synchronization in both JVMs and collect raw client masks")
visual.add_argument("--visual-client-only",action="store_true",help="Enable visual synchronization only in the client JVM")
visual.add_argument("--visual-server-only",action="store_true",help="Enable visual synchronization only in the server JVM")
cli.add_argument("--visual-noise",action="store_true",help="Repeat each original draw to measure renderer drift in a visual mode")
cli.add_argument("--import-list",type=Path,help="Files to omit and rebuild via temporary localhost DevPlayer operator")
generation_option(cli)
cli.add_argument("--seed",type=int,default=424242)
cli.add_argument("--settle",type=int,default=0,choices=range(7),help="Allow initial entity ticks before freezing")
cli.add_argument("--check",action="store_true")
a=cli.parse_args()
visualClient=a.visual_sync or a.visual_client_only
visualServer=a.visual_sync or a.visual_server_only
measureVisual=visualClient or visualServer
if a.dispatcher and not measureVisual:cli.error("--dispatcher requires a visual mode")
if a.visual_noise and not measureVisual:cli.error("--visual-noise requires a visual mode")
lab=HERE
a.jar=product=a.jar.resolve(strict=True)
a.deps=deps=sorted(a.mods.resolve(strict=True).glob("*.jar"))
launch=Launch(a)
out=a.out.resolve()
if out.exists():cli.error("Output must be a new directory")
def sha(f):return hashlib.sha256(f.read_bytes()).hexdigest()
def save(f,data):f.write_text(json.dumps(data,indent=2),encoding="utf-8")
def read(f):return json.loads(f.read_text(encoding="utf-8"))
digest=sha(product)
if a.manifest:ids=[l.split()[0] for l in a.manifest.read_text(encoding="utf-8-sig").splitlines() if l.strip()]
else:
    ids=["iceandfire:sea_serpent"]*3+["cataclysm:the_harbinger","cataclysm:wadjet","environmental:tapir",
        "goblins_tyranny:bard","mowziesmobs:naga","upgrade_aquatic:flare","upgrade_aquatic:thrasher"]

if not 1<=len(ids)<=500:cli.error("Need 1 to 500 IDs")
with ZipFile(a.jar) as jar:generation=cache_generation(a,jar)
inputs={generation:a.cache.resolve(strict=True)}
counts={k:len(list(v.glob("*.ph"))) for k,v in inputs.items()}
if not counts[generation]:cli.error("Use a cache containing .ph files")
seed=a.seed
finalize=True
print("Synced TCP",digest,len(ids),"cases",len(deps),"dependencies",counts,flush=True)
equipment={}
equipment_nbt={}
equipment_age={}
if a.replay_age and not a.equipment:cli.error("--replay-age requires --equipment")
if a.equipment:
    if not finalize:cli.error("--equipment requires COMMAND spawn finalization")
    requests=json.loads(a.equipment.read_text(encoding="utf-8-sig"))
    if not isinstance(requests,dict) or not requests:cli.error("Expected a non-empty equipment manifest by index")
    for key,entry in requests.items():
        if not key.isdecimal() or key!=str(int(key)) or int(key)>=len(ids):
            cli.error(f"Invalid equipment case index {key!r}")
        source={}
        if isinstance(entry,str):
            path=a.equipment.parent/entry
            data=path.read_bytes()
            entry=json.loads(data.decode("utf-8-sig"))
            source={"sample":path.name,"sha256":hashlib.sha256(data).hexdigest()}
        if not isinstance(entry,dict) or entry.get("id")!=ids[int(key)]:
            cli.error(f"Equipment source must match {ids[int(key)]} at index {key}")
        nbt=entry.get("spawnNbt")
        if not isinstance(nbt,str) or not any(name in nbt for name in ("HandItems","ArmorItems")):
            cli.error(f"Missing equipment in spawnNbt at index {key}")
        if a.replay_age:
            baby=entry.get("spawn",{}).get("baby")
            if type(baby)!=bool:cli.error(f"Missing spawn age at index {key}")
            equipment_age[key]=baby
        equipment_nbt[key]=nbt
        equipment[key]={"id":entry["id"],**source,"sourceIndex":entry.get("index")}
    print("Equipment overrides after COMMAND",equipment,flush=True)
if a.continuous:print("Continuous render cadence, simulated ticks 1..42",flush=True)
if a.check:raise SystemExit(0)

def savecsv(path,rows):
    with path.open("w",newline="",encoding="utf-8")as f:
        writer=csv.DictWriter(f,fieldnames=list(dict.fromkeys(k for r in rows for k in r)))
        writer.writeheader();writer.writerows(rows)

def report(origin):
    poses=[];rates=[];tot=Counter()
    def differences(left,right):
        return "|".join(sorted(k for k in left.keys()|right.keys()if left.get(k)!=right.get(k)))
    for index,name in enumerate(ids):
        row={"index":index,"id":name}
        rates.append(row)
        try:
            server=read(out/"samples"/f"server{index}.json")
            row["finalize"]=server.get("finalize","")
            if server.get("error"):raise ValueError(server["error"])
            if str(index) in equipment and not server.get("equipmentReplay"):
                raise ValueError("Missing server equipment confirmation")
            client=read(out/"samples"/f"client{index}.json")
            if client.get("error"):raise ValueError(client["error"])
            if server["id"]!=name or client["id"]!=name or server["spawn"]["uuid"]!=client["received"]["uuid"]:
                raise ValueError("ID/UUID disagreement")
            row["uuid"]=server["spawn"]["uuid"]
            row["serverVariant"]=server["spawn"]["variant"]
            row["clientVariant"]=client["received"]["variant"]
            row["spawnSyncDiff"]=differences(server["spawn"]["synced"],client["received"]["synced"])
            row["width"]=server["spawn"]["width"];row["height"]=server["spawn"]["height"]
            group=[];scores=Counter()
            for i in range(6):
                s=server["poses"][i];c=client["poses"][i]
                sb=s["before"];cb=c["before"]
                if [sb[k] for k in ("x","y","z")]!=origin:
                    raise ValueError("Measured pose does not match the recorded grid center")
                if not(i==s["pose"]==c["pose"] and s["reach"]==c["reach"] and
                       s["eye0"]==c["eye0"] and s["eye120"]==c["eye120"] and
                       all(sb[k]==cb[k] for k in ("entity","uuid","x","y","z","tick","yaw","body","head","pitch"))):
                    raise ValueError("Pose or observer mismatch at pose "+str(i))
                if not len(c["mask"])==len(s["mask"])==len(s["box"])==121:raise ValueError("Bad mask")
                cnt=Counter(x+y for x,y in zip(c["mask"],s["mask"]))
                box=Counter(x+y for x,y in zip(c["mask"],s["box"]))
                item=dict(index=index,id=name,pose=i,tp=cnt["11"],tn=cnt["00"],fp=cnt["01"],fn=cnt["10"],
                    box_tp=box["11"],box_tn=box["00"],box_fp=box["01"],box_fn=box["10"],
                    serverWidth=sb["width"],clientWidth=cb["width"],serverHeight=sb["height"],clientHeight=cb["height"],
                    sizesEqual=all(sb[k]==cb[k]for k in ("width","height","scale")),
                    stateDiff=differences(sb["synced"],cb["synced"]),
                    renderChanges=differences(cb["synced"],c["after"]["synced"]),
                    variantEqual=sb["variant"]==cb["variant"],blocked=s["other"],client_mask=c["mask"],
                    total_mask=s["mask"],box_mask=s["box"])
                if measureVisual:
                    original=c["originalMask"]
                    if len(original)!=121 or set(original)-set("01"):raise ValueError("Invalid original mask")
                    item.update(originalMask=original,maxDisplacement=c.get("maxDisplacement"),
                        unmatchedRays=c["unmatchedRays"],visualChanged=sum(x!=y for x,y in zip(original,c["mask"],strict=True)))
                    if a.visual_noise:
                        repeat=c["repeatMask"]
                        if len(repeat)!=121 or set(repeat)-set("01"):raise ValueError("Invalid repeat mask")
                        item.update(repeatMask=repeat,maxRawDrift=c.get("maxRawDrift"),
                            unmatchedNoiseRays=c["unmatchedNoiseRays"],rawChanged=sum(x!=y for x,y in zip(original,repeat,strict=True)))
                group.append(item);scores.update(cnt)
            poses.extend(group);tot.update(scores)
            row.update(tp=scores["11"],tn=scores["00"],fp=scores["01"],fn=scores["10"],
                percent=100*(scores["11"]+scores["00"])/726,sizesEqual=all(t["sizesEqual"]for t in group),
                variantsEqual=all(t["variantEqual"]for t in group),blocked=sum(t["blocked"]for t in group))
            print(index,name,round(row["percent"],3),row["fp"],row["fn"],"sync",row["spawnSyncDiff"],flush=True)
        except (ValueError,TypeError,KeyError,IndexError,OSError)as error:
            row["error"]=str(error)
            print(index,name,"incomplete",error,flush=True)
    savecsv(out/"grid.csv",poses);savecsv(out/"rates.csv",rates)
    total=sum(tot.values())
    summary=dict(requested=len(ids),complete=len(poses)//6,rays=total,tp=tot["11"],tn=tot["00"],fp=tot["01"],fn=tot["10"],
        percent=100*(tot["11"]+tot["00"])/total if total else None,
        matchedSizes=sum(r.get("sizesEqual",False)for r in rates),above99=sum(r.get("percent",0)>=99 for r in rates))
    save(out/"summary.json",summary)
    print(summary,flush=True)
    return total

def s(t):return struct.pack(">H",len(t))+t.encode()
def i(n):return struct.pack(">i",n)
def tag(kind,key):return bytes([kind])+s(key)
def listing(key,kind,values):return tag(9,key)+bytes([kind])+i(len(values))+b"".join(values)
compound=tag(10,"")+tag(3,"DataVersion")+i(3955)+listing("size",3,[i(5),i(4),i(5)])+listing("palette",10,[tag(8,"Name")+s("minecraft:air")+bytes(1)])+listing("blocks",10,[])+listing("entities",10,[])+bytes(1)

out.mkdir(parents=True,exist_ok=False)
(out/"samples").mkdir()
save(out/"setup.json",dict(version=product.name,sha=digest,seed=seed,ids=ids,finalize=finalize,expand=a.expand,settle=a.settle,
    **({"equipment":equipment} if equipment else {}),
    **({"continuous":True} if a.continuous else {}),
    **({"control":True} if a.control else {}),
    **({"dispatcher":a.dispatcher,"visualClient":visualClient,"visualServer":visualServer,"visualNoise":a.visual_noise} if measureVisual else {}),
    solo=a.solo, nearOrigin=a.near_origin,
    profiles={k:{x.name:sha(x)for x in v.glob("*.ph")}for k,v in inputs.items()}))
with tempfile.TemporaryDirectory(prefix="sync-")as tmp:
    p=Path(tmp)
    game,client=p/"game",p/"client"
    classes=p/"classes"
    classes.mkdir()
    args=p/"compile.args"
    cp=os.pathsep.join(path.as_posix() for path in launch.cp)
    args.write_text('-proc:none -encoding UTF-8 -cp "'+cp+'"',encoding="utf-8")
    hidden([str(launch.javac),"-J-Dfile.encoding=UTF-8","@"+str(args),"-d",str(classes),
            str(lab/"SyncedServer.java"),str(lab/"SyncedClient.java")],p,out/"javac.log",seconds=90)
    for home,package,cl in ((game,"phlab","SyncedServer"),(client,"phclient","SyncedClient")):
        mods=home/"mods"
        mods.mkdir(parents=True)
        for file in [product,*deps]:shutil.copy(file,mods)
        if sha(mods/product.name)!=digest:raise ValueError("JAR changed")
        with ZipFile(mods/(package+".jar"),"w")as z:
            z.writestr("META-INF/neoforge.mods.toml",'modLoader="javafml"\nloaderVersion="[4,)"\nlicense="Private"\n[[mods]]\nmodId="'+package+'"\nversion="1.0"\ndisplayName="Lab"\n')
            for path in (classes/"phlab").glob("*.class"):
                if path.name.startswith(cl)or path.name=="SyncGrid.class":
                    z.write(path,path.relative_to(classes))
            if package=="phlab":z.writestr("data/phlab/structure/empty.nbt",gzip.compress(compound))
        save(out/(home.name+"-mods.json"),{f.name:sha(f)for f in mods.glob("*.jar")})
    missing=set(a.import_list.read_text().splitlines()) if a.import_list else set()
    if missing:
        if not missing<={f.name for f in inputs[generation].glob("*.ph")}:raise ValueError("Unknown input profile")
        (p/"missing").write_text("\n".join(sorted(missing)))
        save(out/"omitted.json",sorted(missing))
    for key,source in inputs.items():
        dst=game/"config/perfecthitbox"/key
        dst.mkdir(parents=True)
        for profile in source.glob("*.ph"):
            if key!=generation or profile.name not in missing:shutil.copy(profile,dst)
    (p/"ids").write_text("\n".join(ids))
    for index,baby in equipment_age.items():(p/("baby"+index)).write_text(str(int(baby)),encoding="ascii")
    for index,nbt in equipment_nbt.items():(p/("equipment"+index)).write_text(nbt,encoding="utf-8")
    (game/"server.properties").write_text("server-ip=127.0.0.1\nserver-port=0\n")
    (client/"options.txt").write_text("version:3465\nrenderDistance:4\nmaxFps:60\nfullscreen:false\npauseOnLostFocus:false\nsoundCategory_master:0.0\ntutorialStep:none\nonboardAccessibility:false\nskipMultiplayerWarning:true\n")
    with socket.socket() as sock:
        sock.bind(("127.0.0.1",0));port=sock.getsockname()[1]
    common={"lab.port":port,"lab.sync":p,"lab.seed":seed,"lab.finalize":str(finalize).lower(),"lab.settle":a.settle}
    if a.continuous:common["lab.continuous"]="true"
    if a.solo:common["lab.solo"]="true"
    if a.control:common["lab.control"]="true"
    if a.near_origin:common["lab.nearOrigin"]="true"
    common["lab.generation"]=generation
    if missing:common["lab.import"]="true"
    servercmd=launch.command(p,{**common,"lab.expand":str(a.expand).lower(),"neoforge.gameTestServer":"true",
        "neoforge.enabledGameTestNamespaces":"phlab"},True)
    clientcmd=launch.command(p,common)
    limit=min(1510,145+len(ids)*5+(120 if missing else 0))
    if a.dispatcher:clientcmd.insert(1,"-Dlab.dispatcher=true")
    if measureVisual:clientcmd.insert(1,"-Dlab.visual=true")
    if a.visual_noise:clientcmd.insert(1,"-Dlab.visualNoise=true")
    if visualClient:clientcmd.insert(1,"-Dperfecthitbox.visualSync=true")
    if visualServer:servercmd.insert(1,"-Dperfecthitbox.visualSync=true")
    def server():
        try:hidden(servercmd,game,out/"server.log",seconds=limit+10)
        finally:(p/"stop").touch()
    try:
        with concurrent.futures.ThreadPoolExecutor(1)as pool:
            task=pool.submit(server)
            try:hidden(clientcmd,client,out/"client.log",seconds=limit)
            finally:
                if not (p/"complete").exists():(p/"abort").touch()
            task.result()
    finally:
        for path in p.glob("*.json"):shutil.copy(path,out/"samples")
        for path in p.glob("seen*"):shutil.copy(path,out/"samples")
        if missing:
            (out/"imported").mkdir(exist_ok=True)
            for name in missing:
                file=game/"config/perfecthitbox"/generation/name
                if file.exists():shutil.copy(file,out/"imported")
        for path in p.glob("mesh*.bin"):shutil.copy(path,out/"samples")
        print("Logs and diagnostics",out,flush=True)
        origin=read(p/"origin") if (p/"origin").exists() else None
        setup=read(out/"setup.json")
        setup["gridCenter"]=origin
        for key,entry in setup.get("equipment",{}).items():
            path=out/"samples"/f"server{key}.json"
            sample=read(path) if path.exists() else {}
            entry["spawnNbt"]=sample.get("equipmentReplay")
            entry["applied"]="equipped" in sample
            entry["spawned"]="spawn" in sample
        save(out/"setup.json",setup)
        if a.near_origin and origin is not None and origin[::2]!=[0.5,0.5]:
            raise RuntimeError("Incorrect near-origin grid center")
        measured=report(origin)
    if not (p/"complete").exists() or not measured:raise RuntimeError("Empty or incomplete run")
