package perfecthitbox;

/** Rebuild vanilla's three-step interpolation from transmitted destinations
 * in the order received by one observer. All coordinates come from the server. */
public final class RemoteMotion {
    public static final double MAX_REPLAY_SHIFT=1.25;
    private static final int SIZE=56;
    public record Walk(float speed,float phase){}
    private final double[] xyz=new double[3*SIZE];
    // Retain the authoritative position at the last few markers separately
    // from the tracker destination, which may lag movement by several ticks.
    private final double[] physical=new double[3*8];
    private final boolean[] updates=new boolean[SIZE];
    private int last,count;
    private int smooth;
    private double ax,ay,az;
    private float yaw,pitch;

    public void reset(){count=smooth=0;}

    /** Request an intermediate vanilla update only when the unsent distance
     * exceeds one smooth step. Leave discontinuities to the vanilla tracker.
     * A shared broadcast must not switch cadence for a mixed audience. */
    public static boolean catchUp(int interval,int observers,int synced,double distanceSquared){
        return interval>1 && interval<=4 && observers>0 && synced==observers &&
            distanceSquared>.25*.25 && distanceSquared<=.70*.70;
    }

    /** A recent fast crossing can put the live body on a ray that was
     * empty in the interpolated view. This is a veto, never a hit test. */
    public boolean rapid(int now){
        if(count<4 || now-last<0 || now-last>1)return false;
        int i=((last-3)&7)*3;
        return far(ax-physical[i],ay-physical[i+1],az-physical[i+2],.25);
    }
    private static boolean far(double x,double y,double z,double max){
        return !(x*x+y*y+z*z<=max*max);
    }
    public void record(int tick,double x,double y,double z,double dx,double dy,double dz,float rot,float tilt){
        if(!Double.isFinite(x+y+z+dx+dy+dz+rot+tilt)){reset();return;}
        if(tick!=last+1 || far(x-ax,y-ay,z-az,.70))reset();
        smooth=count==0 || far(x-ax,y-ay,z-az,.25)?0:Math.min(SIZE,smooth+1);
        int slot=Math.floorMod(tick,SIZE),i=slot*3,j=Math.floorMod(last,SIZE)*3;
        updates[slot]=count==0 || dx!=xyz[j] || dy!=xyz[j+1] || dz!=xyz[j+2] || yaw!=rot || pitch!=tilt;
        last=tick;count=Math.min(SIZE,count+1);
        int pose=(tick&7)*3;
        physical[pose]=x;physical[pose+1]=y;physical[pose+2]=z;
        ax=x;ay=y;az=z;yaw=rot;pitch=tilt;
        xyz[i]=dx;xyz[i+1]=dy;xyz[i+2]=dz;
    }
    public Vec estimate(int now,int tracked,int[] frames,double px,double py,double pz){
        return estimate(now,tracked,frames,px,py,pz,0);
    }
    public Vec estimate(int now,int tracked,int[] frames,double px,double py,double pz,double width){
        return replay(now,tracked,frames,px,py,pz,width,null,false,Double.NaN,now).position();
    }

    /** Only for a fresh single-use receipt already accepted by FrameSync. */
    public Vec confirmed(int now,int tracked,int[] frames,double px,double py,double pz,double width,double delay){
        return adjudicate(now,tracked,frames,px,py,pz,width,delay).position();
    }

    /** Absent history permits live checks. A reconstructed location that
     * violates the motion budget must never be replaced by a live hit. */
    public record Replay(Vec position,boolean rejected){}
    private static final Replay ABSENT=new Replay(null,false), REJECTED=new Replay(null,true);
    public Replay adjudicate(int now,int tracked,int[] frames,double px,double py,double pz,double width,double delay){
        return adjudicate(now,tracked,frames,px,py,pz,width,delay,now);
    }

    /** receivedAt comes from the same server-side receipt as frames. The
     * scheduling gap is independently checked by FrameWindow.freshAttack. */
    public Replay adjudicate(int now,int tracked,int[] frames,double px,double py,double pz,double width,double delay,int receivedAt){
        return replay(now,tracked,frames,px,py,pz,width,null,false,delay,receivedAt);
    }

    /** Reconstruct vanilla's WalkAnimationState from the same interpolation
     * as the attack origin, only while the complete spawn sequence exists. */
    public Walk walk(int now,int tracked,int[] frames,double px,double py,double pz,double width,boolean flying,Vec observed){
        return walk(now,tracked,frames,px,py,pz,width,flying,observed,now);
    }
    public Walk walk(int now,int tracked,int[] frames,double px,double py,double pz,double width,boolean flying,Vec observed,int receivedAt){
        if(frames==null || frames.length<3 || frames.length>MotionCurves.TICKS+1 ||
                frames[0]<tracked || frames[0]>tracked+1 || last-count+1>tracked+1 || observed==null)return null;
        float[] state=new float[2];
        // This query may only reproduce the position already approved for this attack.
        Vec pos=replay(now,tracked,frames,px,py,pz,width,state,flying,3,receivedAt).position();
        if(pos==null || far(pos.x()-observed.x(),pos.y()-observed.y(),pos.z()-observed.z(),.002))return null;
        return new Walk(state[0],state[1]);
    }

    private Replay replay(int now,int tracked,int[] frames,double px,double py,double pz,double width,float[] state,boolean flying,double delay,int receivedAt){
        if(count<3 || now-last<0 || now-last>1 || frames==null ||
            far(px-ax,py-ay,pz-az,.70))return ABSENT;
        int from=Math.max(tracked,last-count+1),prev=from-1,steps=0,seen=0,first=0;
        double x=0,y=0,z=0;
        for(int tick:frames){
            if(tick<from)continue;
            if(tick<prev || tick>last || tick-prev>SIZE)return ABSENT;
            int k=Math.floorMod(tick,SIZE)*3;
            if(seen++==0){
                first=tick;
                x=xyz[k];y=xyz[k+1];z=xyz[k+2];
            }else{
                for(int u=prev;u!=tick;){
                    if(updates[Math.floorMod(++u,SIZE)])steps=3;
                }
                double ox=x,oy=y,oz=z;
                if(steps>0){
                    x+=(xyz[k]-x)/steps;y+=(xyz[k+1]-y)/steps;z+=(xyz[k+2]-z)/steps;
                    steps--;
                }
                if(state!=null){
                    double dx=x-ox,dy=flying?y-oy:0,dz=z-oz;
                    float distance=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
                    state[0]+=(Math.min(4*distance,1f)-state[0])*.4f;
                    state[1]+=state[0];
                }
            }
            prev=tick;
        }
        if(seen<3)return ABSENT;
        int schedule=now-receivedAt;
        if(schedule<0 || schedule>2 || receivedAt-prev<0 || now-prev>5)return REJECTED;
        if(far(px-x,py-y,pz-z,.90)){
            if(!(width>0) || !Double.isFinite(width) || smooth<Math.max(last-prev+3,last-first)
                    || far(px-ax,py-ay,pz-az,.25) || far(px-x,py-y,pz-z,MAX_REPLAY_SHIFT))return REJECTED;
            boolean broad=width>1.5 && !far(px-x,py-y,pz-z,width*.625);
            if(!broad){
                // Do not charge the vanilla interpolation lag to the network.
                // Compare marker to marker: the entity can already have
                // advanced past the last marker by the separately bounded
                // current tick. Neither distance comes from the client.
                // Never choose a second ray or a more favorable position.
                // The network trip ends when the server receives the echo.
                // Keep physical travel and the absolute age at attack time.
                int age=receivedAt-prev,k=(prev&7)*3;
                double sx=physical[k],sy=physical[k+1],sz=physical[k+2];
                boolean withinNetwork=!far(px-sx,py-sy,pz-sz,.90) ||
                        last==now && !far(ax-sx,ay-sy,az-sz,.90);
                if(!(delay>=0 && delay<=3) || age>4 || age>Math.ceil(delay)+1 || now-prev>Math.ceil(delay)+2 ||
                        seen<12 || prev-first<10 || !withinNetwork ||
                        far(sx-x,sy-y,sz-z,.70))return REJECTED;
            }
        }
        // A stationary observer still has a valid animation clock.
        if(!far(px-x,py-y,pz-z,.0005))return new Replay(new Vec(px,py,pz),false);
        return new Replay(new Vec(x,y,z),false);
    }
}
