"""NeoForge 21.1.268 ModDevGradle launch data, resolved on this machine only."""
import gzip
import json
import os
from pathlib import Path
import re
import struct
from zipfile import ZipFile

from hidden import hidden

HERE=Path(__file__).resolve().parent


def read_log(path):
    raw=path.read_bytes()
    text=raw.decode("utf-16" if raw.startswith((b"\xff\xfe",b"\xfe\xff")) else "utf-8-sig",errors="replace")
    matches=[]
    for line in text.splitlines():
        if " Command: " not in line or "net.neoforged.devlaunch.Main" not in line:
            continue
        m=re.search(r" (?:-cp|-classpath) (.+?) net\.neoforged\.devlaunch\.Main(?: |$)",line)
        if m:
            matches.append(m[1].strip('"'))
    if not matches:
        raise ValueError("No Gradle --info DevLaunch command in "+str(path))
    return matches[-1]


def resolve_classpath(value,base):
    files=[]
    for item in value.split(os.pathsep):
        if not item:
            continue
        path=(base/item.strip('"')).resolve()
        # ModDev adds the developer project's classes and resources. They must
        # not provide a second copy of the mod, especially for the off arm.
        if path.suffix.lower()!=".jar":
            continue
        if not path.is_file():
            raise FileNotFoundError(path)
        files.append(path)
    if not files:
        raise ValueError("Empty Java classpath")
    return files


def empty_structure():
    def s(t):return struct.pack(">H",len(t))+t.encode()
    def i(n):return struct.pack(">i",n)
    def tag(kind,key):return bytes([kind])+s(key)
    def listing(key,kind,values):return tag(9,key)+bytes([kind])+i(len(values))+b"".join(values)
    body=tag(10,"")+tag(3,"DataVersion")+i(3955)
    body+=listing("size",3,[i(5),i(4),i(5)])
    body+=listing("palette",10,[tag(8,"Name")+s("minecraft:air")+bytes(1)])
    body+=listing("blocks",10,[])+listing("entities",10,[])+bytes(1)
    return gzip.compress(body,mtime=0)


class Launch:
    def __init__(self,a):
        if os.name!="nt":
            raise RuntimeError("Private Windows desktop required. No visible fallback.")
        if not os.environ.get("JAVA_HOME"):
            raise ValueError("Set JAVA_HOME to JDK 21")
        jdk=Path(os.environ["JAVA_HOME"])/"bin"
        self.java=(jdk/"java.exe").resolve(strict=True)
        self.javac=(jdk/"javac.exe").resolve(strict=True)
        config=json.loads(a.launch.read_text(encoding="utf-8-sig"))
        base=a.launch.resolve().parent
        program=next((x[1:] for x in config.get("args",[]) if x and x.startswith("@") and
                      x.endswith("clientRunProgramArgs.txt")),"build/moddev/clientRunProgramArgs.txt")
        self.program=(base/program).resolve(strict=True)
        self.vm=self.program.with_name("clientRunVmArgs.txt").resolve(strict=True)
        lines=self.program.read_text(encoding="utf-8-sig").splitlines()
        for key in ("--version","--username","--fml.fmlVersion","forgeclientdev","--gameDir"):
            if key not in lines:
                raise ValueError("Unexpected clientRunProgramArgs: missing "+key)
        if lines[lines.index("--gameDir")+1].strip('"')!=".":
            raise ValueError("The launch must use --gameDir . to isolate the game profiles")
        self.server_args="\n".join(lines[:lines.index("--version")]+
                lines[lines.index("--fml.fmlVersion"):lines.index("--username")]).replace("forgeclientdev","forgeserverdev")
        raw=config.get("cp","")
        if a.runtime_log or not raw:
            log=a.runtime_log or next((p for p in (base/"ninfo.log",base.parent/"ninfo.log") if p.is_file()),None)
            if not log:
                raise ValueError("Empty launch.cp. Supply --runtime-log from runClient --info")
            raw=read_log(log)
        self.runtime=resolve_classpath(raw,base)
        if not any(f.name.lower().startswith("devlaunch-") for f in self.runtime):
            raise ValueError("Missing DevLaunch runtime. Supply --runtime-log")
        if any(f.name.lower().startswith("perfecthitbox") for f in self.runtime):
            raise ValueError("Remove Perfect Hitbox from the developer runtime classpath")
        self.cp=resolve_classpath(config["compile"],base)+[a.jar,*a.deps]

    def command(self,p,properties,server=False):
        program=self.program
        if server:
            program=p/"server.args"
            program.write_text(self.server_args,encoding="utf-8")
        elif "lab.user" in properties:
            lines=self.program.read_text(encoding="utf-8-sig").splitlines()
            lines[lines.index("--username")+1]=properties["lab.user"]
            program=p/"client.args"
            program.write_text("\n".join(lines),encoding="utf-8")
        return [str(self.java),"-Xmx2500m" if server else "-Xmx4G","-Xms512m","-XX:ActiveProcessorCount=4",
                "-Dfile.encoding=UTF-8",*(f"-D{k}={v}" for k,v in properties.items()),"@"+str(self.vm),
                "-cp",os.pathsep.join(map(str,self.runtime)),"net.neoforged.devlaunch.Main","@"+str(program)]

    def fixtures(self,a,p):
        name={"accuracy":"Remote","calibrate":"Calibrate","perf":"Perf"}[a.mode]
        server=HERE/(name+"Server.java")
        if name=="Perf" and not a.boss:
            # Compile the vanilla scenario without a hard dependency on Tensura.
            src=server.read_text(encoding="utf-8")
            src=src[:src.index("    private static class Boss {")]+src[src.index("    private static void move()"):]
            src=src.replace("if(boss)Boss.start(level);","if(boss)throw new AssertionError();")
            src=src.replace("if(boss && actors.isEmpty())Boss.find(level);","")
            server=p/server.name
            server.write_text(src,encoding="utf-8")
        classes=p/"classes"
        classes.mkdir()
        args=p/"compile.args"
        cp=os.pathsep.join(path.as_posix() for path in self.cp)
        args.write_text('-proc:none -encoding UTF-8 -cp "'+cp+'"',encoding="utf-8")
        hidden([str(self.javac),"-J-Dfile.encoding=UTF-8","@"+str(args),"-d",str(classes),
                str(server),str(HERE/(name+"Client.java"))],p,a.out/"javac.log",seconds=90)
        jars=[]
        for package in ("phlab","phclient"):
            jar=p/(package+".jar")
            with ZipFile(jar,"w") as z:
                z.writestr("META-INF/neoforge.mods.toml",'modLoader="javafml"\nloaderVersion="[4,)"\nlicense="Private"\n[[mods]]\nmodId="'+package+'"\nversion="1.0"\ndisplayName="Lab"\n')
                for file in sorted((classes/package).rglob("*.class")):
                    z.write(file,file.relative_to(classes))
                if package=="phlab":
                    z.writestr("data/phlab/structure/empty.nbt",empty_structure())
            jars.append(jar)
        return jars
