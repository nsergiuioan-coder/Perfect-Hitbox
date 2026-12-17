package perfecthitbox;

import java.io.IOException;
import java.util.Arrays;

/** One consecutive recording. Surfaces are detached, read-only renderer output.
 * The worker owns the recording once the last sample has been added. */
public final class TransitionGeometry {
    private final Surface[] samples=new Surface[MotionCurves.TICKS];
    private final double[] yaw=new double[MotionCurves.TICKS];
    private double width,height;
    private int count;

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
        return data;
    }
}
