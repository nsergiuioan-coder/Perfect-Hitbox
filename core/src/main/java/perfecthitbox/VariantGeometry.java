package perfecthitbox;

import java.io.IOException;

/** Convert a world-oriented renderer snapshot into a size-independent rigid pose. */
public final class VariantGeometry {
    private VariantGeometry() {}
    public static byte[] encode(Surface mesh,double width,double height,double yaw)throws IOException{
        if(!(width>0 && height>0 && Double.isFinite(width+height+yaw)))throw new IOException("Invalid dimensions");
        double a=Math.toRadians(yaw),c=Math.cos(a),s=Math.sin(a);
        double[] xyz=mesh.xyz().clone();
        for(int i=0;i<xyz.length;i+=3){
            double x=xyz[i],z=xyz[i+2];
            xyz[i]=c*x+s*z;xyz[i+2]=c*z-s*x;
        }
        var local=new Surface(xyz,mesh.indices());
        try{return FaceBudget.rigid(local,width,height,true);}
        catch(MotionCurves.OutsideBounds outside){
            return FaceBudget.rigid(BoundedSurface.clip(local,width,height),width,height,true);
        }
    }
}
