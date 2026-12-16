package perfecthitbox;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Local, pre-baked collision cells in coordinates normalized to mob dimensions. */
public final class Volumes {
    private final Map<String,float[][]> profiles=new HashMap<>();
    private Volumes() {}
    public static void write(OutputStream output,Map<String,float[][]> profiles) throws IOException {
        try(var out=new DataOutputStream(new BufferedOutputStream(new java.util.zip.GZIPOutputStream(output)))) {
            out.writeInt(0x50485631);
            out.writeInt(profiles.size());
            for(var entry:new TreeMap<>(profiles).entrySet()) {
                out.writeUTF(entry.getKey());
                if(entry.getValue().length!=3)throw new IOException("Pose count");
                for(float[] cells:entry.getValue()) {
                    if(cells.length%6!=0 || cells.length>8192*6 || cells.length==0)throw new IOException("Cell count");
                    out.writeShort(cells.length/6);
                    for(float v:cells)out.writeFloat(v);
                }
            }
        }
    }
    public void includeMissing(Volumes extras){extras.profiles.forEach(profiles::putIfAbsent);}
    public static Volumes load(InputStream input) throws IOException {
        var result=new Volumes();
        try(var in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(input)))) {
            if(in.readInt()!=0x50485631) throw new IOException("Unknown collision profile format");
            int count=in.readInt(), total=0;
            if(count<=0 || count>16384) throw new IOException("Profile count");
            for(int i=0;i<count;i++) {
                String name=in.readUTF();
                float[][] poses=new float[3][];
                if(result.profiles.put(name,poses)!=null) throw new IOException("Duplicate "+name);
                for(int j=0;j<3;j++) {
                    int n=in.readUnsignedShort();
                    if(n==0 || n>8192 || (total+=n)>1000000) throw new IOException("Cell count");
                    float[] data=poses[j]=new float[n*6];
                    for(int k=0;k<data.length;k++) {
                        float v=data[k]=in.readFloat();
                        if(!(Math.abs(v)<=8) || (k%6>=3 && v<=data[k-3]))
                            throw new IOException("Invalid extent for "+name);
                    }
                }
            }
            if(in.read()!=-1)throw new IOException("Trailing profile bytes");
        }
        return result;
    }
    public int size(){return profiles.size();}
    public boolean contains(String name){return profiles.containsKey(name);}
    public double distance(String name, Ray local, double width, double height, double yaw, double head) {
        float[][] poses=profiles.get(name);
        if(poses==null || !Double.isFinite(head))return Double.POSITIVE_INFINITY;
        return first(poses[head>25?1:head< -25?2:0],local,width,height,yaw);
    }
    static double first(float[] cells, Ray ray, double width, double height, double yaw) {
        if(!(width>0 && height>0 && Double.isFinite(yaw)))return Double.POSITIVE_INFINITY;
        double a=Math.toRadians(yaw), c=Math.cos(a), s=Math.sin(a);
        Vec p=ray.origin(), d=ray.unitDirection();
        // Inverse of Minecraft body yaw. Keep direction unnormalized so t stays in blocks.
        double x=(c*p.x()+s*p.z())/width,y=p.y()/height,z=(c*p.z()-s*p.x())/width;
        double dx=(c*d.x()+s*d.z())/width,dy=d.y()/height,dz=(c*d.z()-s*d.x())/width;
        double best=Double.POSITIVE_INFINITY;
        outer: for(int i=0;i<cells.length;i+=6) {
            double near=0,far=Math.min(best,ray.reach());
            for(int k=0;k<3;k++) {
                double o=k==0?x:k==1?y:z, v=k==0?dx:k==1?dy:dz;
                double min=cells[i+k]-o,max=cells[i+k+3]-o;
                if(v==0) {
                    if(min>0 || max<0)continue outer;
                } else {
                    double l=min/v,h=max/v;
                    near=Math.max(near,Math.min(l,h));
                    far=Math.min(far,Math.max(l,h));
                    if(!(near<=far)) continue outer;
                }
            }
            best=Math.min(best,near);
        }
        return best;
    }
}
