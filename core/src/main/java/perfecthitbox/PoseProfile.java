package perfecthitbox;

import java.io.*;
import java.util.zip.*;

/** A bounded, geometry-only collision proxy. The authority supplies the ray,
 * dimensions and angles. No executable expressions, textures or identifiers. */
public final class PoseProfile {
    public static final int MAX_BYTES=30000, MAX_FACES=1024, FRAMES=9;
    private static final double MISS=Double.POSITIVE_INFINITY;
    private final MotionCurves curves;
    private final double extent;
    private final boolean rotates,view;
    private record Sample(double head,double pitch,int time,Surface mesh) {}
    private volatile Sample previous;
    private final int[] indices;
    public static int yaw(int i){return (i%3-1)*45;}
    public static int pitch(int i){return (i/3-1)*35;}

    private PoseProfile(MotionCurves curves,boolean rotates,boolean view) {
        this.view=view;
        this.rotates=rotates;
        this.curves=curves;
        this.extent=curves.extent;
        indices=new int[curves.slots[0].length/3];
        for(int i=0;i<indices.length;i++)indices[i]=i;
    }

    public static byte[] encode(Surface[] samples,double width,double height) throws IOException {
        return encode(samples,width,height,true);
    }
    public static byte[] encode(Surface[] samples,double width,double height,boolean rotates) throws IOException {
        var precise=new short[FRAMES][];
        for(int i=0;i<FRAMES;i++)precise[i]=MotionCurves.fine(samples[i],width,height);
        byte[] fine=MotionCurves.fineStatic(precise,rotates);
        if(fine!=null)return fine;
        short[][][] values=new short[FRAMES][1][];
        for(int i=0;i<FRAMES;i++)values[i][0]=MotionCurves.quantize(samples[i],width,height);
        return MotionCurves.encode(values,rotates,0,0);
    }
    public static PoseProfile read(byte[] data) throws IOException {
        if(data.length>MAX_BYTES)throw new IOException("Payload size");
        try(var in=new DataInputStream(new BufferedInputStream(new InflaterInputStream(new ByteArrayInputStream(data))))){
            int format=in.readInt();
            if(format<0x50485034 || format>SharedMotion.FORMAT)throw new IOException("Unknown pose format");
            boolean rotates=in.readBoolean();
            boolean view=in.readBoolean();
            if(view && format==SharedMotion.FORMAT)throw new IOException("Unsupported observer motion");
            int n=in.readUnsignedShort();
            if(n<1 || n>MAX_FACES)throw new IOException("Face count");
            var curves=MotionCurves.read(in,n,format);
            if(view && curves.step==0)throw new IOException("Empty view profile");
            return new PoseProfile(curves,rotates,view);
        }
    }
    public int cost(){return curves.cost();}
    public boolean moving(){return !view && curves.step!=0;}
    /** Inferred by comparing independent first renders with continuous playback. */
    public boolean followsAge(){return moving() && curves.ageDriven;}
    public int faces(){return indices.length/3;}
    // Interpolate the constant, sine and cosine components of each rotation.
    private static double[] weights(double angle,double step) {
        double a=Math.toRadians(Math.clamp(angle,-step,step));
        double s=Math.toRadians(step);
        double sum=(1-Math.cos(a))/(1-Math.cos(s)),diff=Math.sin(a)/Math.sin(s);
        return new double[]{(sum-diff)*.5,1-sum,(sum+diff)*.5};
    }
    public double distance(Ray ray,double width,double height,double yaw,double head,double pitch) {
        return distance(ray,width,height,yaw,head,pitch,0,1);
    }
    public double distance(Ray ray,double width,double height,double yaw,double head,double pitch,int elapsed,int firstUpdate) {
        if(!(width>0 && height>0 && Double.isFinite(width+height+yaw+head+pitch)))return MISS;
        double a=rotates?Math.toRadians(yaw):0,c=Math.cos(a),s=Math.sin(a);
        Vec p=ray.origin(),d=ray.unitDirection();
        var o=new Vec((c*p.x()+s*p.z())/width,p.y()/height,(c*p.z()-s*p.x())/width);
        var dir=new Vec((c*d.x()+s*d.z())/width,d.y()/height,(c*d.z()-s*d.x())/width);
        var local=new Ray(o,dir,ray.reach());
        double limit=extent*1.65;
        double near=0,far=ray.reach();
        for(int k=0;k<3;k++){
            double x=k==0?o.x():k==1?o.y():o.z(),v=k==0?dir.x():k==1?dir.y():dir.z();
            if(v==0){if(Math.abs(x)>limit)return MISS;continue;}
            double l=(-limit-x)/v,h=(limit-x)/v;
            near=Math.max(near,Math.min(l,h));
            far=Math.min(far,Math.max(l,h));
            if(near>far)return MISS;
        }
        int t=curves.phase(elapsed,firstUpdate);
        Sample cached=previous;
        if(!view && cached!=null && cached.time==t && cached.head==head && cached.pitch==pitch)
            return Direct.first(local,cached.mesh,MISS).map(Hit::distance).orElse(MISS);
        int size=curves.slots[0].length;
        double[] xyz=new double[size];
        if(view) {
            double u=(Math.atan2(o.x(),o.z())/(2*Math.PI)+.5)*(curves.count-1);
            double v=4+Math.atan2(o.y()*height,Math.hypot(o.x(),o.z())*width)*8/Math.PI;
            int x=Math.clamp((int)u,0,curves.count-2),y=Math.clamp((int)v,0,7);
            for(int i=0;i<2;i++)for(int j=0;j<2;j++){
                short[] row=curves.paths[x+i],slot=curves.slots[y+j];
                double w=(i==0?1-u+x:u-x)*(j==0?1-v+y:v-y)/curves.scale;
                for(int k=0;k<size;k++)xyz[k]+=w*row[slot[k]];
            }
            return Direct.first(local,new Surface(xyz,indices),MISS).map(Hit::distance).orElse(MISS);
        }
        double[] hx=weights(head,45),vy=weights(pitch,35);
        int stride=Math.max(1,curves.step);
        short[] path=curves.paths[t/stride];
        int fract=t%stride;
        for(int i=0;i<FRAMES;i++) {
            double w=hx[i%3]*vy[i/3]/curves.scale;
            if(w==0)continue;
            short[] slot=curves.slots[i];
            if(fract==0){
                for(int j=0;j<size;j++)xyz[j]+=path[slot[j]]*w;
            }else{
                short[] next=curves.paths[t/stride+1];
                double b=w*fract/stride;
                for(int j=0;j<size;j++)xyz[j]+=path[slot[j]]*(w-b)+next[slot[j]]*b;
            }
        }
        Surface surface=new Surface(xyz,indices);
        previous=new Sample(head,pitch,t,surface);
        return Direct.first(local,surface,MISS).map(Hit::distance).orElse(MISS);
    }
}
