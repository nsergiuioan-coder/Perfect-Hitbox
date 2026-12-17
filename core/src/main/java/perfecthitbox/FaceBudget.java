package perfecthitbox;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;

/** Rank exterior triangles once, then keep the same slots across all poses. */
public final class FaceBudget {
    private final int original;
    private final int[] ranked;

    public FaceBudget(Surface pose) throws IOException {
        this(pose,pose.faceCount()>PoseProfile.MAX_FACES);
    }
    FaceBudget(Surface pose,boolean exposure) throws IOException {
        original=pose.faceCount();
        if(original<1 || original>32768)throw new IOException("Recording face count");
        Integer[] order=new Integer[original];
        double[] scores=new double[original];
        int[] ix=pose.indices();
        double[] p=pose.xyz();
        for(int i=0;i<original;i++) {
            int a=3*ix[3*i],b=3*ix[3*i+1],c=3*ix[3*i+2];
            double x=p[b]-p[a],y=p[b+1]-p[a+1],z=p[b+2]-p[a+2];
            double u=p[c]-p[a],v=p[c+1]-p[a+1],w=p[c+2]-p[a+2];
            double dx=y*w-z*v,dy=z*u-x*w,dz=x*v-y*u;
            scores[i]=dx*dx+dy*dy+dz*dz;
            if(!Double.isFinite(scores[i]))throw new IOException("Invalid area");
            order[i]=i;
        }
        if(exposure)SurfaceExposure.prioritize(pose,scores);
        Arrays.sort(order,Comparator.comparingDouble((Integer i)->-scores[i]));
        if(scores[order[0]]==0)throw new IOException("Empty model");
        ranked=Arrays.stream(order).mapToInt(Integer::intValue).toArray();
    }
    public Surface select(Surface pose,int limit) throws IOException {
        if(pose.faceCount()!=original)throw new IOException("Different topology");
        if(limit<1 || limit>PoseProfile.MAX_FACES)throw new IOException("Invalid budget");
        if(original<=limit)return pose;
        int[] indices=new int[3*limit];
        for(int i=0;i<limit;i++)System.arraycopy(pose.indices(),3*ranked[i],indices,3*i,3);
        return new Surface(pose.xyz(),indices);
    }

    /** Last resort for an otherwise valid mesh that exceeds the wire budget.
     * Keep rigid body rotation. Never interpolate unrelated triangles. */
    public static byte[] rigid(Surface pose,double width,double height,boolean rotates) throws IOException {
        FaceBudget budget=new FaceBudget(pose);
        for(int limit=Math.min(pose.faceCount(),PoseProfile.MAX_FACES);limit>=1;limit=limit*3/4) {
            short[] row=MotionCurves.quantize(budget.select(pose,limit),width,height);
            var fixed=new short[PoseProfile.FRAMES][1][];
            for(short[][] frame:fixed)frame[0]=row;
            try{return MotionCurves.encode(fixed,rotates,0,0);}
            catch(IOException tooLarge){if(limit<=64)throw tooLarge;}
        }
        throw new IOException("Rigid profile too large");
    }
}
