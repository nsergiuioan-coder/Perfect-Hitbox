package perfecthitbox;

import java.util.Arrays;
import java.util.Map;

/** Infer one synchronized scale field from independent instances captured
 * at the same pose and bounding dimensions, before clipping or quantization. */
public final class UniformScale {
    private UniformScale(){}
    public record Sample(Surface mesh,Map<Integer,Double> values) {}

    // Require a size change well above float rounding in the renderer.
    private static final double MIN_RATIO=1.05, RELATIVE_ERROR=2e-6;

    // A synchronized size can also have been applied during refreshDimensions.
    // Only cancel it if both dimensions independently confirm the same ratio.
    public static double residual(double field,double width,double height,double baseWidth,double baseHeight){
        if(!(field>=1./64 && field<=64))return Double.NaN;
        if(baseWidth>0 && baseHeight>0 &&
                Math.abs(width/baseWidth-field)<=RELATIVE_ERROR*field &&
                Math.abs(height/baseHeight-field)<=RELATIVE_ERROR*field)return 1;
        return field;
    }

    public static int infer(Sample... samples){
        if(samples==null || samples.length<3)return -1;
        for(var sample:samples){
            if(sample==null || sample.values()==null || !valid(sample.mesh()))return -1;
            if(sample.mesh().xyz().length!=samples[0].mesh().xyz().length ||
                    !Arrays.equals(sample.mesh().indices(),samples[0].mesh().indices()))return -1;
        }
        int match=-1;
        double[] scales=new double[samples.length];
        for(Integer id:samples[0].values().keySet()){
            // SynchedEntityData reserves 255 as the end of the field list.
            if(id==null || id<0 || id>254 || !matches(samples,id,scales))continue;
            if(match!=-1)return -1;
            match=id;
        }
        return match;
    }

    private static boolean matches(Sample[] samples,int id,double[] scales){
        double low=64,high=0;
        for(int i=0;i<samples.length;i++){
            Double value=samples[i].values().get(id);
            if(value==null || !(value>=1./64 && value<=64))return false;
            scales[i]=value;
            low=Math.min(low,value);
            high=Math.max(high,value);
        }
        if(high<low*MIN_RATIO)return false;
        // Check the full normalized range, so no reference sample or
        // ordering can hide a deformation of a single corner.
        double floor=1;
        for(int i=0;i<samples.length;i++){
            double extent=0;
            for(double x:samples[i].mesh().xyz())extent=Math.max(extent,Math.abs(x));
            floor=Math.min(floor,extent/scales[i]);
        }
        for(int j=0;j<samples[0].mesh().xyz().length;j++){
            double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
            for(int i=0;i<samples.length;i++){
                double x=samples[i].mesh().xyz()[j]/scales[i];
                if(!Double.isFinite(x))return false;
                min=Math.min(min,x);
                max=Math.max(max,x);
            }
            if(max-min>RELATIVE_ERROR*Math.max(floor,Math.max(Math.abs(min),Math.abs(max))))return false;
        }
        return true;
    }

    private static boolean valid(Surface mesh){
        if(mesh==null || mesh.xyz()==null || mesh.indices()==null)return false;
        double[] p=mesh.xyz();
        int[] ix=mesh.indices();
        if(p.length%3!=0 || ix.length%3!=0 || ix.length==0)return false;
        for(double x:p)if(!Double.isFinite(x))return false;
        for(int i:ix)if(i<0 || i>=p.length/3)return false;
        // Renderers may retain collapsed slots, but a mesh made entirely
        // of points or lines provides no evidence of a usable surface.
        for(int i=0;i<ix.length;i+=3){
            int a=3*ix[i],b=3*ix[i+1],c=3*ix[i+2];
            double x=p[b]-p[a],y=p[b+1]-p[a+1],z=p[b+2]-p[a+2];
            double u=p[c]-p[a],v=p[c+1]-p[a+1],w=p[c+2]-p[a+2];
            double area=Math.abs(x*v-y*u)+Math.abs(x*w-z*u)+Math.abs(y*w-z*v);
            if(area>0 && Double.isFinite(area))return true;
        }
        return false;
    }
}
