package perfecthitbox;

import java.util.ArrayList;

/** Query emitted primitives immediately. Only one primitive per pass stays live. */
public final class ClickStream {
    private static final int[] TRIANGLES={0,1,2,0,2,3};
    private final Ray ray;
    private final double limit;
    private final ArrayList<Pass> passes=new ArrayList<>();
    private int vertices;
    private boolean invalid;

    public ClickStream(Ray ray,double wall) {
        this.ray=ray;
        limit=Direct.exclusiveWallLimit(wall);
    }

    public Pass open(Assembler.Mode mode) {
        if (passes.size()>=4096) {
            invalid=true;
            throw new IllegalStateException("Too many passes");
        }
        var pass=new Pass(mode==Assembler.Mode.QUADS ? 4 : 3);
        passes.add(pass);
        return pass;
    }

    public final class Pass {
        private final Surface primitive=new Surface(new double[12],TRIANGLES);
        private final int width;
        private int count,faces,closest=-1;
        private double best=limit;

        private Pass(int width) { this.width=width; }

        public void accept(double x,double y,double z) {
            if (++vertices>1048576 || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                invalid=true;
                throw new IllegalArgumentException("Invalid click geometry");
            }
            double[] p=primitive.xyz();
            int i=3*count++;
            p[i]=x;p[i+1]=y;p[i+2]=z;
            if (count==width) {
                count=0;
                visit(0,3,6);
                if (width==4) visit(1,6,9);
            }
        }

        private void visit(int triangle,int b,int c) {
            double[] p=primitive.xyz();
            double x=p[b]-p[0],y=p[b+1]-p[1],z=p[b+2]-p[2];
            double u=p[c]-p[0],v=p[c+1]-p[1],w=p[c+2]-p[2];
            if (x*v==y*u && x*w==z*u && y*w==z*v) return;
            double distance=Direct.distance(ray,primitive,triangle);
            if (distance>=0 && distance<=ray.reach() && distance<best) {
                closest=faces;
                best=distance;
            }
            faces++;
        }
    }

    public int faces() {
        int total=0;
        for (var pass:passes) total+=pass.faces;
        return total;
    }

    public Hit hit() {
        if (invalid) throw new IllegalStateException("Invalid stream");
        int base=0;
        Hit hit=null;
        // A later buffer may have emitted first. Break ties in request order.
        for (var pass:passes) {
            if (pass.count!=0) throw new IllegalStateException("Partial primitive");
            if (pass.closest>=0 && (hit==null || pass.best<hit.distance()))
                hit=new Hit(base+pass.closest,pass.best);
            base+=pass.faces;
        }
        return hit;
    }
}
