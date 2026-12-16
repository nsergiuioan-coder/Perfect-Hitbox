package perfecthitbox;

import java.io.IOException;

/** Intersect source triangles with the accepted volume, without adding end caps.
 * Used only when a model extends beyond the maximum normalized coordinates. */
public final class BoundedSurface {
    private BoundedSurface() {}
    public static Surface clip(Surface source,double width,double height) throws IOException {
        if(!(width>0 && height>0 && Double.isFinite(width+height)) || source.faceCount()>16384)
            throw new IOException("Invalid clipping bounds");
        var mesh=new Assembler(Assembler.Mode.TRIANGLES);
        // A triangle gains at most one corner per clipping plane.
        double[][] a=new double[10][3], b=new double[10][3];
        int output=0;
        for(int i=0;i<source.faceCount();i++){
            int n=3;
            for(int j=0;j<3;j++){
                int v=source.indices()[i*3+j]*3;
                for(int d=0;d<3;d++){
                    double x=source.xyz()[v+d];
                    if(!Double.isFinite(x))throw new IOException("Invalid corner");
                    a[j][d]=x;
                }
            }
            for(int plane=0;plane<6 && n>=3;plane++){
                int axis=plane/2;
                double sign=(plane%2==0?1:-1),bound=8*(axis==1?height:width);
                int m=0;
                for(int j=0;j<n;j++){
                    var u=a[j==0?n-1:j-1];var v=a[j];
                    double du=bound-sign*u[axis],dv=bound-sign*v[axis];
                    if((du<0 && dv>0)||(du>0 && dv<0)){
                        double t=du/(du-dv);
                        for(int d=0;d<3;d++)b[m][d]=d==axis?sign*bound:u[d]+(v[d]-u[d])*t;
                        m++;
                    }
                    if(dv>=0)System.arraycopy(v,0,b[m++],0,3);
                }
                n=m;
                var tmp=a;a=b;b=tmp;
            }
            for(int j=2;j<n;j++){
                if(++output>16384)throw new IOException("Clipped mesh too large");
                emit(mesh,a[0]);emit(mesh,a[j-1]);emit(mesh,a[j]);
            }
        }
        var result=mesh.finish();
        if(result.faceCount()==0)throw new IOException("No geometry inside bounds");
        return result;
    }
    private static void emit(Assembler mesh,double[] v){mesh.accept(v[0],v[1],v[2]);}
}
