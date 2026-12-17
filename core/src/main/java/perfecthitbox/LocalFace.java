package perfecthitbox;

/** One triangle from a local render pass, in entity space. No ray or hit
 * result crosses the thread boundary. The receiving thread owns the ray. */
public final class LocalFace {
    private final Surface triangle;
    private static final int[] INDICES={0,1,2};
    LocalFace(double[] p,double dx,double dy,double dz){
        double[] xyz=p.clone();
        for(int i=0;i<9;i+=3){
            xyz[i]+=dx;xyz[i+1]+=dy;xyz[i+2]+=dz;
        }
        triangle=new Surface(xyz,INDICES);
    }

    public boolean withinBounds(double width,double height){
        if(!(width>0 && height>0 && Double.isFinite(width+height)))return false;
        double[] xyz=triangle.xyz();
        for(int i=0;i<9;i++)
            if(!(Math.abs(xyz[i])<=8*(i%3==1?height:width)))return false;
        return true;
    }

    public double distance(Ray ray){
        double t=Direct.distance(ray,triangle,0);
        return t>=0 && t<=ray.reach()?t:Double.POSITIVE_INFINITY;
    }
}
