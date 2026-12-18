package perfecthitbox;

import java.util.ArrayList;

/** Detect simultaneous, non-smooth extensions of otherwise rigid parts.
 * Observe only complete, separately timed draws of one live instance. The
 * measured displacements are local to the client and never sent upstream. */
public final class VisualPulse {
    private static final int LIMIT=32;
    private static final Vec X=new Vec(1,0,0),Y=new Vec(0,1,0),Z=new Vec(0,0,1);
    private int age=-1,observations;
    private double tolerance,limit;
    private double[] previous,before;
    private int[][] parts;
    private byte[] slots;
    private boolean disabled,transition;
    private int corners;

    public boolean active(){return slots!=null;}
    public record Bounds(int parts,int corners,double limit,double tolerance){
        public boolean accepts(Surface surface){
            return VisualAlignment.valid(surface) && surface.indices().length==corners;
        }
    }
    public Bounds bounds(){return active()?new Bounds(parts.length,corners,limit,tolerance):null;}
    public boolean done(){return disabled || active();}
    public boolean needsSample(int tick){return !done() && tick!=age;}
    public boolean[] requiredCorners(){
        if(!active())return null;
        var required=new boolean[slots.length];
        for(int i=0;i<slots.length;i++)required[i]=slots[i]!=0;
        return required;
    }
    private void stop(){
        disabled=true;
        before=previous=null;
        if(!active())parts=null;
    }
    private static double norm(double x,double y,double z){return Math.sqrt(x*x+y*y+z*z);}

    // Reject rotations, shear and re-ordered geometry before preparing a
    // translation. Return the mean vector to cancel quantization noise.
    private boolean delta(Surface a,Surface b,int[] part,double[] out,int pos){
        double x=0,y=0,z=0;
        for(int i:part){
            int p=a.indices()[i]*3,q=b.indices()[i]*3;
            x+=b.xyz()[q]-a.xyz()[p];
            y+=b.xyz()[q+1]-a.xyz()[p+1];
            z+=b.xyz()[q+2]-a.xyz()[p+2];
        }
        x/=part.length;y/=part.length;z/=part.length;
        if(norm(x,y,z)>limit)return false;
        for(int i:part){
            int p=a.indices()[i]*3,q=b.indices()[i]*3;
            if(Math.abs(b.xyz()[q]-a.xyz()[p]-x)>tolerance ||
               Math.abs(b.xyz()[q+1]-a.xyz()[p+1]-y)>tolerance ||
               Math.abs(b.xyz()[q+2]-a.xyz()[p+2]-z)>tolerance)return false;
        }
        out[pos]=x;out[pos+1]=y;out[pos+2]=z;
        return true;
    }

    private boolean compatible(Surface a,Surface b){
        return VisualAlignment.valid(a) && VisualAlignment.valid(b) &&
                a.indices().length==b.indices().length && (corners==0 || corners==a.indices().length);
    }

    public void observe(Surface current,Surface reference,int tick){
        observe(current,reference,tick,false);
    }

    /** A change of reference is not an animation impulse. Keep the bounded
     * sampling budget, but start a new three-draw comparison. */
    public void observe(Surface current,Surface reference,int tick,boolean usingTransition){
        if(done() || tick==age)return;
        if(tick<0 || !compatible(current,reference)){stop();return;}
        if(parts==null){
            corners=current.indices().length;
            var groups=VisualAlignment.components(current);
            if(groups.size()<4 || groups.size()>128){stop();return;}
            parts=groups.toArray(int[][]::new);
            double radius=0;
            for(int i=0;i<current.xyz().length;i+=3)
                radius=Math.max(radius,norm(current.xyz()[i],current.xyz()[i+1],current.xyz()[i+2]));
            tolerance=Math.clamp(radius*.003,.001,.012);
            limit=Math.min(1,radius*.45);
        }
        if(age+1!=tick || transition!=usingTransition)before=previous=null;
        transition=usingTransition;
        age=tick;
        double[] next=new double[parts.length*3];
        for(int i=0;i<parts.length;i++){
            if(!delta(current,reference,parts[i],next,i*3))next[i*3]=Double.NaN;
        }
        if(before!=null)detect(next);
        before=previous;
        previous=next;
        if(++observations>=14 || active())stop();
    }

    private void detect(double[] next){
        int anchors=0;
        var moving=new ArrayList<int[]>();
        double scale=0,x=0,y=0,z=0;
        for(int j=0;j<parts.length;j++){
            int i=3*j;
            double ax=next[i],ay=next[i+1],az=next[i+2];
            double bx=previous[i],by=previous[i+1],bz=previous[i+2];
            double cx=before[i],cy=before[i+1],cz=before[i+2];
            if(!Double.isFinite(ax+bx+cx))continue;
            if(Math.max(norm(ax,ay,az),Math.max(norm(bx,by,bz),norm(cx,cy,cz)))<=tolerance*2){
                anchors+=parts[j].length;
                continue;
            }
            double dx=ax-2*bx+cx,dy=ay-2*by+cy,dz=az-2*bz+cz;
            double accel=norm(dx,dy,dz);
            if(accel<tolerance*8 || parts[j].length<6)continue;
            // Relative motion must reverse along one axis. A smooth drift
            // or a part rotating around its joint cannot enroll.
            if((ax-bx)*(bx-cx)+(ay-by)*(by-cy)+(az-bz)*(bz-cz)>=0)continue;
            if(norm(ay*dz-az*dy,az*dx-ax*dz,ax*dy-ay*dx)>tolerance*3*accel)continue;
            if(scale==0)scale=accel;
            if(Math.abs(accel-scale)>tolerance*6)return;
            x+=dx;y+=dy;z+=dz;
            moving.add(parts[j]);
        }
        // Opposed directions rule out camera drift or whole-model shifts.
        if(anchors*5<corners || moving.size()<4 || moving.size()>LIMIT ||
                norm(x,y,z)>scale*moving.size()*.15)return;
        slots=new byte[corners];
        parts=moving.toArray(int[][]::new);
        for(int i=0;i<parts.length;i++)for(int k:parts[i])slots[k]=(byte)(i+1);
    }

    public VisualAlignment.Frame frame(Surface current,Surface reference){
        if(!active() || !compatible(current,reference))return null;
        var transforms=new VisualAlignment.Transform[parts.length+1];
        double[] d=new double[3];
        double x=0,y=0,z=0,scale=0;
        for(int i=0;i<parts.length;i++){
            if(!delta(current,reference,parts[i],d,0))return null;
            double length=norm(d[0],d[1],d[2]);
            if(i==0)scale=length;
            if(Math.abs(length-scale)>tolerance*5)return null;
            x+=d[0];y+=d[1];z+=d[2];
            transforms[i+1]=new VisualAlignment.Transform(X,Y,Z,new Vec(d[0],d[1],d[2]));
        }
        if(norm(x,y,z)>tolerance*parts.length*3)return null;
        return new VisualAlignment.Frame(slots,transforms);
    }
}
