package perfecthitbox;

/** Axis-aligned sections of rendered triangles and convex quads. Input and
 * output are relative to the mob, so camera motion never slides the grid. */
public final class SurfaceSections {
    private SurfaceSections() {}
    @FunctionalInterface public interface Segment {
        boolean emit(float x,float y,float z,float u,float v,float w);
    }
    public static boolean trace(float[] p,int vertices,float spacing,Segment sink){
        if((vertices!=3 && vertices!=4) || !(spacing>0) || !Float.isFinite(spacing))return false;
        int n=vertices*3;
        for(int i=0;i<n;i++)if(!Float.isFinite(p[i]))return false;
        for(int axis=0;axis<3;axis++){
            float low=p[axis],high=low;
            for(int i=3;i<n;i+=3){
                low=Math.min(low,p[i+axis]);
                high=Math.max(high,p[i+axis]);
            }
            if(high-low<1e-6f)continue;
            // A fixed integer step keeps very large or malformed coordinates bounded.
            double start=Math.ceil(low/(double)spacing-.5),end=Math.ceil(high/(double)spacing-.5);
            if(end-start>256 || Math.abs(start)>1000000)return false;
            for(int plane=(int)start;plane<(int)end;plane++){
                float h=(plane+.5f)*spacing;
                float x=0,y=0,z=0;
                boolean found=false;
                for(int a=n-3,b=0;b<n;a=b,b+=3){
                    float av=p[a+axis],bv=p[b+axis];
                    if((av<=h)==(bv<=h))continue;
                    float t=(h-av)/(bv-av);
                    float u=p[a]+t*(p[b]-p[a]),v=p[a+1]+t*(p[b+1]-p[a+1]),w=p[a+2]+t*(p[b+2]-p[a+2]);
                    if(found){
                        float dx=u-x,dy=v-y,dz=w-z;
                        if(dx*dx+dy*dy+dz*dz>1e-10f && !sink.emit(x,y,z,u,v,w))return false;
                        found=false;
                    }else{x=u;y=v;z=w;found=true;}
                }
            }
        }
        return true;
    }
}
