package perfecthitbox;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** The age trajectory is independent of the limb clock. A second sequence
 * records only the difference between resting and walking on the same tick.
 * A server can discard the latter without changing the resting geometry. */
public final class WalkTransition {
    private static final int MAGIC=0x50485731;
    static final int HEADER=6,MAX_DELTA=4;
    public static final float SPEED=.60f, STEP=.5f;
    private final PoseProfile rest;
    private final MotionCurves delta;
    private final int[] indices;

    private WalkTransition(PoseProfile rest,MotionCurves delta){
        this.rest=rest;
        this.delta=delta;
        indices=new int[rest.faces()*3];
        for(int i=0;i<indices.length;i++)indices[i]=i;
    }

    static byte[] pack(byte[] base,byte[] field)throws IOException{
        int size=HEADER+base.length+field.length;
        if(size>PoseProfile.MAX_BYTES)throw new IOException("Transition too large");
        return ByteBuffer.allocate(size).putInt(MAGIC).putShort((short)base.length).put(base).put(field).array();
    }
    public static WalkTransition read(byte[] data)throws IOException{
        if(data.length>PoseProfile.MAX_BYTES)throw new IOException("Transition too large");
        if(data.length<HEADER || ByteBuffer.wrap(data).getInt()!=MAGIC)
            return new WalkTransition(PoseProfile.read(data),null);
        int split=HEADER+Short.toUnsignedInt(ByteBuffer.wrap(data).getShort(4));
        if(split<=HEADER || split>=data.length)throw new IOException("Empty transition");
        var rest=PoseProfile.read(Arrays.copyOfRange(data,HEADER,split));
        var field=PoseProfile.read(Arrays.copyOfRange(data,split,data.length));
        if(rest.transitionCurves()==null || field.transitionCurves()==null || rest.faces()!=field.faces() ||
                field.transitionCurves().extent>MAX_DELTA)
            throw new IOException("Incompatible walking geometry");
        return new WalkTransition(rest,field.transitionCurves());
    }
    public PoseProfile rest(){return rest;}
    public boolean walking(){return delta!=null;}
    public int cost(){return rest.cost()+(delta==null?0:delta.cost());}

    private record Row(short[] lo,short[] hi,short[] slots,double fraction,double weight){
        double value(int index){
            int slot=slots[index];
            return weight*(lo[slot]+fraction*(hi[slot]-lo[slot]));
        }
    }

    private static Row row(MotionCurves curves,double at,double amplitude){
        double t=at/curves.step;
        int i=(int)t;
        return new Row(curves.paths[i],curves.paths[Math.min(i+1,curves.count-1)],curves.slots[4],t-i,amplitude/curves.scale);
    }

    // Limb phase and body age advance at different rates. Carry a measured
    // displacement with the triangle that produced it as the body turns.
    // Use real lengths here, before yaw, since height and width can differ.
    private static boolean basis(double[] v,int i,double[] axes){
        double x=v[i+3]-v[i],y=v[i+4]-v[i+1],z=v[i+5]-v[i+2];
        double a=v[i+6]-v[i],b=v[i+7]-v[i+1],c=v[i+8]-v[i+2];
        double nx=y*c-z*b,ny=z*a-x*c,nz=x*b-y*a;
        double edge=Math.sqrt(x*x+y*y+z*z),normal=Math.sqrt(nx*nx+ny*ny+nz*nz);
        if(!(edge>1e-6 && normal>1e-6*edge))return false;
        axes[0]=x/=edge;axes[1]=y/=edge;axes[2]=z/=edge;
        axes[6]=nx/=normal;axes[7]=ny/=normal;axes[8]=nz/=normal;
        axes[3]=ny*z-nz*y;axes[4]=nz*x-nx*z;axes[5]=nx*y-ny*x;
        return true;
    }

    private static void displace(double[] xyz,int i,Row original,Row motion,double width,double height,
                                 double[] sample,double[] from,double[] to){
        for(int k=0;k<9;k++){
            sample[k]=original.value(i+k)*(k%3==1?height:width);
        }
        boolean rotate=basis(sample,0,from) && basis(xyz,i,to);
        for(int j=i;j<i+9;j+=3){
            double x=motion.value(j)*width,y=motion.value(j+1)*height,z=motion.value(j+2)*width;
            if(rotate){
                double u=x*from[0]+y*from[1]+z*from[2];
                double v=x*from[3]+y*from[4]+z*from[5];
                double w=x*from[6]+y*from[7]+z*from[8];
                x=u*to[0]+v*to[3]+w*to[6];
                y=u*to[1]+v*to[4]+w*to[7];
                z=u*to[2]+v*to[5]+w*to[8];
            }
            xyz[j]+=x;xyz[j+1]+=y;xyz[j+2]+=z;
        }
    }

    /** Test exactly one synthesized surface. No choice between moving and
     * stationary hits, and no movement information accepted from the client. */
    public double distance(Ray ray,double width,double height,double yaw,int elapsed,RemoteMotion.Walk walk){
        if(!walking() || elapsed<0 || elapsed>=MotionCurves.TICKS || walk==null || !(walk.speed()>0) ||
                !(walk.speed()<=1 && walk.phase()>=0 && walk.phase()<=STEP*(MotionCurves.TICKS-1)) ||
                !(width>0 && height>0 && Double.isFinite(width+height+yaw)))
            return rest.distance(ray,width,height,yaw,0,0,elapsed,1);
        double[] xyz=new double[indices.length*3];
        var current=row(rest.transitionCurves(),elapsed,1);
        var original=row(rest.transitionCurves(),walk.phase()/STEP,1);
        var motion=row(delta,walk.phase()/STEP,walk.speed()/SPEED);
        for(int k=0;k<xyz.length;k++)xyz[k]=current.value(k)*(k%3==1?height:width);
        double[] sample=new double[9],from=new double[9],to=new double[9];
        for(int k=0;k<xyz.length;k+=9)displace(xyz,k,original,motion,width,height,sample,from,to);
        double a=Math.toRadians(yaw),c=Math.cos(a),s=Math.sin(a);
        for(int i=0;i<xyz.length;i+=3){
            if(Math.abs(xyz[i])>8*width || Math.abs(xyz[i+1])>8*height || Math.abs(xyz[i+2])>8*width)
                return Double.POSITIVE_INFINITY;
            double x=xyz[i],z=xyz[i+2];
            xyz[i]=c*x-s*z;
            xyz[i+2]=s*x+c*z;
        }
        return Direct.first(ray,new Surface(xyz,indices),Double.POSITIVE_INFINITY)
            .map(Hit::distance).orElse(Double.POSITIVE_INFINITY);
    }
}
