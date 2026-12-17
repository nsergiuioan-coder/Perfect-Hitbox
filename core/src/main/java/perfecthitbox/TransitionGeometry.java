package perfecthitbox;

import java.io.IOException;
import java.util.Arrays;

/** One consecutive recording. Surfaces are detached, read-only renderer output.
 * The worker owns the recording once the last sample has been added. */
public final class TransitionGeometry {
    private final Surface[] samples=new Surface[MotionCurves.TICKS];
    private final Surface[] walking=new Surface[MotionCurves.TICKS];
    private final double[] yaw=new double[MotionCurves.TICKS];
    private double width,height;
    private int count;

    /** Optional render-only probe, paired with the same tick's rest mesh. */
    public void walking(Surface probe){
        if(count==0 || probe==null)return;
        var rest=samples[count-1];
        if(probe.xyz().length==rest.xyz().length && Arrays.equals(probe.indices(),rest.indices()))
            walking[count-1]=probe;
    }

    private byte[] walkDelta(int budget)throws IOException{
        if(budget<1024)return null;
        var path=new short[count][];
        boolean moved=false;
        for(int t=0;t<count;t++){
            if(walking[t]==null)return null;
            double a=Math.toRadians(yaw[t]),c=Math.cos(a),s=Math.sin(a);
            var rest=samples[t];
            var xyz=walking[t].xyz().clone();
            for(int i=0;i<xyz.length;i+=3){
                double x=xyz[i]-rest.xyz()[i],z=xyz[i+2]-rest.xyz()[i+2];
                xyz[i]=c*x+s*z;
                xyz[i+1]-=rest.xyz()[i+1];
                xyz[i+2]=c*z-s*x;
            }
            path[t]=MotionCurves.quantize(new Surface(xyz,rest.indices()),width,height);
            for(short value:path[t]){
                int magnitude=Math.abs((int)value);
                // Allow half a quantization step for the coarsest encoding.
                // An unusable extra draw must not invalidate the base pose.
                if(magnitude>WalkTransition.MAX_DELTA*4095-4)return null;
                if(magnitude>=4)moved=true;
            }
        }
        return moved?MotionCurves.walkDelta(path,budget):null;
    }

    public void add(int tick,Surface mesh,double w,double h,double bodyYaw) throws IOException {
        if(count==samples.length || tick!=count+1)throw new IOException("Nonconsecutive transition");
        if(!(w>0 && h>0 && Double.isFinite(w+h+bodyYaw)))throw new IOException("Invalid dimensions or yaw");
        if(mesh==null || mesh.xyz()==null || mesh.indices()==null ||
                mesh.xyz().length%3!=0 || mesh.xyz().length>9*PoseProfile.MAX_FACES ||
                mesh.indices().length%3!=0 || mesh.faceCount()<1 || mesh.faceCount()>PoseProfile.MAX_FACES)
            throw new IOException("Invalid transition surface");
        if(count==0){
            for(int index:mesh.indices())if(index<0 || index>=mesh.xyz().length/3)
                throw new IOException("Invalid vertex");
            width=w;
            height=h;
        }else if(w!=width || h!=height || mesh.xyz().length!=samples[0].xyz().length ||
                !Arrays.equals(mesh.indices(),samples[0].indices())){
            throw new IOException("Transition shape changed");
        }
        yaw[count]=bodyYaw;
        samples[count++]=mesh;
    }

    /** Remove body yaw before fitting a non-looping trajectory. Only neutral
     * samples are available, so all nine angle slots use the same path. */
    public byte[] encode() throws IOException {
        if(count!=samples.length)throw new IOException("Incomplete transition");
        short[][] path=new short[count][];
        for(int t=0;t<count;t++){
            Surface mesh=samples[t];
            double a=Math.toRadians(yaw[t]),c=Math.cos(a),s=Math.sin(a);
            double[] xyz=mesh.xyz().clone();
            for(int i=0;i<xyz.length;i+=3){
                double x=xyz[i],z=xyz[i+2];
                xyz[i]=c*x+s*z;
                xyz[i+2]=c*z-s*x;
            }
            path[t]=MotionCurves.quantize(new Surface(xyz,mesh.indices()),width,height);
        }
        var frames=new short[PoseProfile.FRAMES][][];
        Arrays.fill(frames,path);
        byte[] data=MotionCurves.encode(frames,true,12,0,false,true,null);
        // The general encoder may fall back to a rigid pose or reduce faces.
        var profile=PoseProfile.read(data);
        if(!profile.followsAge() || profile.faces()!=samples[0].faceCount())
            throw new IOException("Transition exceeded the motion budget");
        try {
            byte[] delta=walkDelta(PoseProfile.MAX_BYTES-data.length-WalkTransition.HEADER);
            if(delta!=null)return WalkTransition.pack(data,delta);
        }catch(IOException ignored){ /* keep the original transition */ }
        return data;
    }
}
