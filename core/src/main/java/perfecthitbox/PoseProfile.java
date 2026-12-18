package perfecthitbox;

import java.io.*;
import java.util.zip.*;

/** A bounded, geometry-only collision proxy. The authority supplies the ray,
 * dimensions and angles. No executable expressions, textures or identifiers. */
public final class PoseProfile {
    public static final int MAX_BYTES=30000, MAX_FACES=1024, FRAMES=9;
    private static final double MISS=Double.POSITIVE_INFINITY;
    private final MotionCurves curves;
    private final BodyRotation body;
    private final double extent;
    private final boolean rotates,view,initialAngles;
    private final int scaleField,yawSpan;
    private static final int VISUAL_HEADER=0x50485631;
    private final java.util.BitSet unstable;
    private final boolean doubled;
    private final VisualDynamics dynamics;
    public VisualDynamics dynamics(){return dynamics;}
    private static final int SCALE_HEADER=0x50485331;
    private static final int INITIAL_HEADER=0x50485231; // PHR1
    private static final int ID_HEADER=0x50484931, ID_BYTES=13;
    private final IdMotion idMotion;
    private final LocalYaw localYaw;
    private record Sample(double head,double pitch,double time,double yaw,double width,double height,Surface mesh) {}
    private volatile Sample previous;
    private final int[] indices;
    public static int yaw(int i){return (i%3-1)*45;}
    public static int pitch(int i){return (i/3-1)*35;}

    private PoseProfile(MotionCurves curves,boolean rotates,boolean view,int scaleField) {
        this(curves,rotates,view,scaleField,null);
    }
    private PoseProfile(MotionCurves curves,boolean rotates,boolean view,int scaleField,BodyRotation body) {
        this(curves,rotates,view,scaleField,body,null,false,null,null,false);
    }
    private PoseProfile(MotionCurves curves,boolean rotates,boolean view,int scaleField,BodyRotation body,IdMotion idMotion,boolean initialAngles,LocalYaw localYaw,java.util.BitSet unstable,boolean seated) {
        this.yawSpan=seated?RiderPose.MAX_YAW:45;
        this.unstable=unstable;
        this.localYaw=localYaw;
        this.initialAngles=initialAngles;
        this.idMotion=idMotion;
        this.body=body;
        this.scaleField=scaleField;
        this.view=view;
        this.rotates=rotates;
        this.curves=curves;
        this.extent=body==null?curves.extent:8;
        indices=new int[(body==null?curves.slots[0].length:body.size())/3];
        for(int i=0;i<indices.length;i++)indices[i]=i;
        doubled=unstable!=null && identicalHalves();
        dynamics=rotates && !view && body==null && scaleField<0 && idMotion==null && !initialAngles &&
                localYaw==null && unstable==null?VisualDynamics.infer(curves):null;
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
    /** A scaled profile carries only a field index. Its value must be read
     * from the authoritative entity at the time of each collision query. */
    public static byte[] scaled(byte[] encoded,int field) throws IOException {
        var base=read(encoded);
        if(field<0 || field>254 || encoded.length>MAX_BYTES-5 || base.unstable!=null || base.scaleField()!=-1 || base.idMotion!=null || base.localYaw!=null || base.initialAngles)
            throw new IOException("Invalid scale binding");
        return java.nio.ByteBuffer.allocate(encoded.length+5).putInt(SCALE_HEADER)
            .put((byte)field).put(encoded).array();
    }
    public int scaleField(){return scaleField;}
    public boolean retainsInitialAngles(){return initialAngles;}
    /** Keep the full set of angles for use outside the initial physical state.
     * The server derives the initial orientation from pairing, never the wire. */
    public static byte[] withInitialAngles(byte[] encoded)throws IOException{
        if(encoded.length>MAX_BYTES-4)throw new IOException("Initial angle payload size");
        var wrapped=java.nio.ByteBuffer.allocate(encoded.length+4).putInt(INITIAL_HEADER).put(encoded).array();
        read(wrapped);
        return wrapped;
    }
    public IdMotion idMotion(){return idMotion;}
    public static byte[] withIdMotion(byte[] data,IdMotion motion)throws IOException{
        if(motion==null || data.length>MAX_BYTES-ID_BYTES)throw new IOException("Invalid ID motion payload");
        var base=read(data);
        if(base.unstable!=null || !base.followsAge() || base.scaleField>=0 || base.idMotion!=null || base.localYaw!=null)throw new IOException("Invalid ID motion base");
        return java.nio.ByteBuffer.allocate(data.length+ID_BYTES).putInt(ID_HEADER)
            .putDouble(motion.period()).put((byte)motion.stride()).put(data).array();
    }
    public boolean visualCandidate(){return unstable!=null || dynamics!=null;}

    // The full server geometry is unchanged. Split only if corresponding
    // coordinates refer to identical trajectories at every angle and the
    // instability mask repeats exactly. A single coincident draw is insufficient.
    private boolean identicalHalves(){
        int n=indices.length/2;
        if(n<6 || n%3!=0 || 2*n!=indices.length)return false;
        for(int i=0;i<n;i++)if(unstable.get(i)!=unstable.get(i+n))return false;
        for(short[] row:curves.slots)
            if(!java.util.Arrays.equals(row,0,3*n,row,3*n,6*n))return false;
        return true;
    }

    /** Number of identical visual passes represented by the given buffer.
     * Zero indicates incompatible topology. */
    public int visualCopies(int corners){
        if(unstable==null)return 0;
        if(corners==indices.length)return 1;
        return doubled && corners==indices.length/2?2:0;
    }

    private static final int INSTANCE_DELTA=12;

    /** A small appendage can vary visibly even when the average over the
     * whole mesh is below one quantization unit. Request the existing full
     * probe sequence before deciding whether the variation is ID-driven. */
    public static boolean needsInstanceProbes(short[] first,short[] next){
        if(first==null || next==null || first.length!=next.length || first.length==0 ||
                first.length%9!=0 || first.length>MAX_FACES*9)return false;
        int total=0;
        for(int i=0;i<first.length;i++){
            int delta=Math.abs(first[i]-next[i]);
            if(delta>INSTANCE_DELTA)return true;
            total+=delta;
        }
        return total>first.length;
    }

    // Independently spawned instances at the same age and angles. A bit
    // describes an ordered triangle corner, never a texture or a bone ID.
    public static byte[] markUnstable(byte[] data,short[][] probes)throws IOException{
        var profile=read(data);
        if(profile.unstable!=null || profile.body!=null || !profile.rotates || profile.view ||
                profile.initialAngles || profile.scaleField>=0 || profile.idMotion!=null ||
                profile.localYaw!=null || profile.moving() && !profile.followsAge() || probes.length<2)return data;
        int n=profile.indices.length;
        var bits=new java.util.BitSet(n);
        short[] first=probes[0];
        for(short[] probe:probes){
            if(probe==null || probe.length!=3*n)return data;
            for(int i=0;i<probe.length;i++)if(Math.abs(probe[i]-first[i])>INSTANCE_DELTA)bits.set(i/3);
        }
        byte[] mask=bits.toByteArray();
        if(mask.length==0 || bits.cardinality()>(profile.moving()?n/2:n*3/5) || data.length+6+mask.length>MAX_BYTES)return data;
        return java.nio.ByteBuffer.allocate(data.length+6+mask.length).putInt(VISUAL_HEADER)
                .putShort((short)mask.length).put(mask).put(data).array();
    }
    public static PoseProfile read(byte[] data) throws IOException {
        return read(data,false);
    }
    static PoseProfile read(byte[] data,boolean seated) throws IOException {
        if(data.length>MAX_BYTES)throw new IOException("Payload size");
        int field=-1,offset=0;
        boolean initial=data.length>=4 && java.nio.ByteBuffer.wrap(data).getInt()==INITIAL_HEADER;
        if(initial)offset=4;
        IdMotion motion=null;
        if(data.length>=ID_BYTES && java.nio.ByteBuffer.wrap(data).getInt()==ID_HEADER){
            var input=java.nio.ByteBuffer.wrap(data);
            try{motion=new IdMotion(input.getDouble(4),Byte.toUnsignedInt(input.get(12)));}
            catch(IllegalArgumentException ex){throw new IOException("Invalid ID clock",ex);}
            offset=ID_BYTES;
        }
        if(data.length>=5 && java.nio.ByteBuffer.wrap(data).getInt()==SCALE_HEADER){
            field=Byte.toUnsignedInt(data[4]);
            if(field==255)throw new IOException("Reserved scale field");
            offset=5;
        }
        java.util.BitSet unstable=null;
        if(data.length>=6 && java.nio.ByteBuffer.wrap(data).getInt()==VISUAL_HEADER){
            int size=Short.toUnsignedInt(java.nio.ByteBuffer.wrap(data).getShort(4));
            if(size==0 || size>MAX_FACES*3/8 || 6+size>=data.length || data[5+size]==0)
                throw new IOException("Invalid visual mask");
            offset=6+size;
            unstable=java.util.BitSet.valueOf(java.util.Arrays.copyOfRange(data,6,offset));
        }
        int yawLength=0;
        if(data.length>=6 && java.nio.ByteBuffer.wrap(data).getInt()==LocalYaw.MAGIC){
            yawLength=Short.toUnsignedInt(java.nio.ByteBuffer.wrap(data).getShort(4));
            if(yawLength==0 || yawLength>=data.length-6)throw new IOException("Invalid yaw field length");
            offset=6+yawLength;
        }
        var source=new ByteArrayInputStream(data,offset,data.length-offset);
        try(var in=new DataInputStream(new BufferedInputStream(new InflaterInputStream(source)))){
            int format=in.readInt();
            if(format==BodyRotation.FORMAT && unstable==null && motion==null && !initial && yawLength==0)return new PoseProfile(null,true,false,field,BodyRotation.read(in));
            if(format<0x50485034 || format>SharedMotion.FORMAT)throw new IOException("Unknown pose format");
            boolean rotates=in.readBoolean();
            boolean view=in.readBoolean();
            if(view && format==SharedMotion.FORMAT)throw new IOException("Unsupported observer motion");
            int n=in.readUnsignedShort();
            if(n<1 || n>MAX_FACES)throw new IOException("Face count");
            var curves=MotionCurves.read(in,n,format);
            if(view && curves.step==0)throw new IOException("Empty view profile");
            if(motion!=null && (view || curves.step==0 || !curves.ageDriven))throw new IOException("Invalid ID sequence");
            if(initial && (!rotates || view || curves.step!=0))throw new IOException("Invalid initial angle base");
            if(yawLength!=0 && (!rotates || view || curves.step==0))throw new IOException("Invalid articulated rotation");
            LocalYaw yaw=yawLength==0?null:LocalYaw.read(data,yawLength,n);
            if(unstable!=null && (!rotates || view || curves.step!=0 && !curves.ageDriven ||
                    unstable.length()>n*3 || unstable.cardinality()>(curves.step==0?n*9/5:n*3/2)))throw new IOException("Invalid visual base");
            return new PoseProfile(curves,rotates,view,field,null,motion,initial,yaw,unstable,seated);
        }
    }
    public int cost(){return body==null?curves.cost()+(localYaw==null?0:localYaw.cost()):body.cost();}
    public boolean moving(){return body==null && !view && curves.step!=0;}
    /** Inferred by comparing independent first renders with continuous playback. */
    public boolean followsAge(){return moving() && curves.ageDriven;}
    MotionCurves transitionCurves(){
        return rotates && followsAge() && scaleField<0 && idMotion==null && localYaw==null ? curves : null;
    }
    public int faces(){return indices.length/3;}
    // Interpolate the constant, sine and cosine components of each rotation.
    private static double[] weights(double angle,double step) {
        double a=Math.toRadians(Math.clamp(angle,-step,step));
        double s=Math.toRadians(step);
        double sum=(1-Math.cos(a))/(1-Math.cos(s)),diff=Math.sin(a)/Math.sin(s);
        return new double[]{(sum-diff)*.5,1-sum,(sum+diff)*.5};
    }
    private double axisLimit(){return extent*1.65+(localYaw==null?0:2);}

    /** Conservative rejection only for a fixed choice of profile. The local
     * slabs in distance() fit inside this rotation-independent sphere. Enlarge
     * it for every position accepted by replay, including the live blocker.
     * Defer ambiguous inputs to the normal validation path. */
    public boolean outsideReplay(Ray ray,double x,double y,double z,double width,double height){
        Vec origin=ray.origin(),dir=ray.unitDirection();
        double dx=x-origin.x(),dy=y-origin.y(),dz=z-origin.z();
        double norm=dir.x()*dir.x()+dir.y()*dir.y()+dir.z()*dir.z();
        if(!(width>0 && height>0 && norm>.99 && norm<1.01 && ray.reach()>0 &&
                ray.reach()<=1e6 && Math.abs(dx)+Math.abs(dy)+Math.abs(dz)<=1e7))return false;
        double t=Math.clamp((dx*dir.x()+dy*dir.y()+dz*dir.z())/norm,0,ray.reach());
        dx-=dir.x()*t;dy-=dir.y()*t;dz-=dir.z()*t;
        double radius=axisLimit()*Math.sqrt(2*width*width+height*height)+RemoteMotion.MAX_REPLAY_SHIFT+1e-6;
        return dx*dx+dy*dy+dz*dz>radius*radius;
    }

    public double distance(Ray ray,double width,double height,double yaw,double head,double pitch) {
        return distance(ray,width,height,yaw,head,pitch,0,1);
    }
    public double distance(Ray ray,double width,double height,double yaw,double head,double pitch,int elapsed,int firstUpdate) {
        return distance(ray,width,height,yaw,head,pitch,elapsed,firstUpdate,0);
    }
    public double distance(Ray ray,double width,double height,double yaw,double head,double pitch,int elapsed,int firstUpdate,int entityId) {
        if(!(width>0 && height>0 && Double.isFinite(width+height+yaw+head+pitch)))return MISS;
        double a=rotates?Math.toRadians(yaw):0,c=Math.cos(a),s=Math.sin(a);
        Vec p=ray.origin(),d=ray.unitDirection();
        var o=new Vec((c*p.x()+s*p.z())/width,p.y()/height,(c*p.z()-s*p.x())/width);
        var dir=new Vec((c*d.x()+s*d.z())/width,d.y()/height,(c*d.z()-s*d.x())/width);
        var local=new Ray(o,dir,ray.reach());
        double limit=axisLimit();
        double near=0,far=ray.reach();
        for(int k=0;k<3;k++){
            double x=k==0?o.x():k==1?o.y():o.z(),v=k==0?dir.x():k==1?dir.y():dir.z();
            if(v==0){if(Math.abs(x)>limit)return MISS;continue;}
            double l=(-limit-x)/v,h=(limit-x)/v;
            near=Math.max(near,Math.min(l,h));
            far=Math.min(far,Math.max(l,h));
            if(near>far)return MISS;
        }
        if(body!=null){
            Sample cached=previous;
            if(cached==null || cached.head!=yaw || cached.pitch!=pitch){
                Surface result=body.surface(yaw,weights(pitch,35),indices);
                if(result==null)return MISS;
                previous=cached=new Sample(yaw,pitch,0,yaw,width,height,result);
            }
            return Direct.first(local,cached.mesh,MISS).map(Hit::distance).orElse(MISS);
        }
        int size=curves.slots[0].length;
        if(view) {
            double[] xyz=new double[size];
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
        Surface mesh=sample(head,pitch,yaw,c,s,elapsed,firstUpdate,entityId,width,height);
        return mesh==null?MISS:Direct.first(local,mesh,MISS).map(Hit::distance).orElse(MISS);
    }

    /** Fit only during registration. Never mutate the local renderer model. */
    public VisualAlignment align(Surface local,double width,double height,double head,double pitch,int elapsed) {
        if(unstable==null || local==null || local.indices()==null)return null;
        int corners=local.indices().length;
        var target=reference(width,height,head,pitch,elapsed,corners);
        if(target==null)return null;
        return VisualAlignment.masked(local,target,corners==indices.length?unstable:unstable.get(0,corners),!moving());
    }
    /** Equal phase, dimensions and angles imply the same immutable target. */
    public int referencePhase(int elapsed){
        return dynamics==null && transitionCurves()==null?-1:curves.phase(elapsed,1);
    }
    public boolean repeatedBody(){return doubled && !moving();}
    public Surface reference(double width,double height,double head,double pitch,int elapsed){
        return reference(width,height,head,pitch,elapsed,indices.length);
    }
    public Surface reference(double width,double height,double head,double pitch,int elapsed,int corners){
        if((visualCopies(corners)==0 && !(corners==indices.length && (dynamics!=null || transitionCurves()!=null))) || !(width>0 && height>0 && Double.isFinite(width+height+head+pitch)) || elapsed<0)return null;
        var mesh=sample(head,pitch,0,1,0,elapsed,1,0,width,height);
        if(mesh==null)return null;
        var xyz=java.util.Arrays.copyOf(mesh.xyz(),3*corners);
        for(int i=0;i<xyz.length;i++)xyz[i]*=i%3==1?height:width;
        return new Surface(xyz,java.util.Arrays.copyOf(indices,corners));
    }
    private Surface sample(double head,double pitch,double yaw,double c,double s,int elapsed,int firstUpdate,int entityId,double width,double height){
        double t=idMotion==null?curves.phase(elapsed,firstUpdate):idMotion.phase(entityId,elapsed);
        Sample cached=previous;
        if(cached!=null && cached.time==t && cached.head==head && cached.pitch==pitch &&
                (dynamics==null || cached.width==width && cached.height==height) && (localYaw==null || cached.yaw==yaw))
            return cached.mesh;
        int size=curves.slots[0].length;
        double[] xyz=new double[size];
        double[] hx=weights(head,yawSpan),vy=weights(pitch,35);
        int stride=Math.max(1,curves.step);
        int frame=(int)t/stride;
        short[] path=curves.paths[frame];
        double fraction=(t-frame*stride)/stride;
        int nextIndex=frame+1;
        if(fraction>0 && nextIndex==curves.paths.length){
            // A fractional period may wrap between the last sample and zero.
            if(idMotion==null)return null;
            fraction=(t-frame*stride)/(idMotion.period()-frame*stride);
            nextIndex=0;
        }
        for(int i=0;i<FRAMES;i++) {
            double w=hx[i%3]*vy[i/3]/curves.scale;
            if(w==0)continue;
            short[] slot=curves.slots[i];
            if(curves.staticValues!=null){
                for(int j=0;j<size;j++)xyz[j]+=curves.staticValues[slot[j]]*w;
            }else if(fraction==0){
                for(int j=0;j<size;j++)xyz[j]+=path[slot[j]]*w;
            }else{
                short[] next=curves.paths[nextIndex];
                double b=w*fraction;
                for(int j=0;j<size;j++)xyz[j]+=path[slot[j]]*(w-b)+next[slot[j]]*b;
            }
        }
        if(localYaw!=null){
            localYaw.apply(xyz,c,s);
            for(double value:xyz)if(Math.abs(value)>8)return null;
        }
        if(dynamics!=null)dynamics.pitch(xyz,width,height,head,pitch);
        Surface surface=new Surface(xyz,indices);
        previous=new Sample(head,pitch,t,yaw,width,height,surface);
        return surface;
    }
}
