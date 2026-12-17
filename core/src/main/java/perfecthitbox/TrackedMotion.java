package perfecthitbox;

/** Server-side estimate of the position rendered after processing tracker
 * updates. A change to the network destination restarts the interpolation.
 * Match the integrated renderer clock before testing any attack ray. */
public final class TrackedMotion {
    private static final int CAPACITY=5;
    private static final double STEP_LIMIT=.70, MAX_OFFSET=.90;
    private final double[] positions=new double[3*CAPACITY];
    private final boolean[] fresh=new boolean[CAPACITY];
    private int age,steps,samples,changed;
    private double x,y,z,tx,ty,tz,ax,ay,az;
    private float yaw,pitch;

    public void reset(){samples=0;steps=0;}

    public void advance(int tick,double actualX,double actualY,double actualZ,
                        double dstX,double dstY,double dstZ,float newYaw,float newPitch){
        if(!Double.isFinite(actualX+actualY+actualZ+dstX+dstY+dstZ+newYaw+newPitch)){
            reset();return;
        }
        if(samples==0 || tick!=age+1 ||
                far(actualX-ax,actualY-ay,actualZ-az,STEP_LIMIT) ||
                far(dstX-x,dstY-y,dstZ-z,MAX_OFFSET)){
            reset();
            x=actualX;y=actualY;z=actualZ;
            tx=dstX;ty=dstY;tz=dstZ;
            changed=tick;
        }else if(dstX!=tx || dstY!=ty || dstZ!=tz || newYaw!=yaw || newPitch!=pitch){
            tx=dstX;ty=dstY;tz=dstZ;
            steps=3;
            changed=tick;
        }
        if(steps>0){
            x+=(tx-x)/steps;y+=(ty-y)/steps;z+=(tz-z)/steps;
            steps--;
        }
        age=tick;ax=actualX;ay=actualY;az=actualZ;
        yaw=newYaw;pitch=newPitch;
        int i=Math.floorMod(tick,CAPACITY)*3;
        fresh[i/3]=tick-changed<=4;
        positions[i]=x;positions[i+1]=y;positions[i+2]=z;
        samples=Math.min(samples+1,CAPACITY);
    }

    private static boolean far(double x,double y,double z,double max){
        return !(x*x+y*y+z*z<=max*max);
    }

    /** In-process time alignment. The renderer can finish the last packet
     * before the next server tick. Never extrapolate beyond that packet.
     * Position deltas on the wire are quantized to 1/4096 of a block. */
    public double align(double rx,double ry,double rz){
        if(samples<2)return NO_MATCH;
        double a=x,b=y,c=z;
        if(fresh[Math.floorMod(age,CAPACITY)] && !far(rx-a,ry-b,rz-c,.001))return 0;
        // A packet arriving mid-interpolation can yield a fractional tick.
        // Only accept a reference on an existing segment. No aim data here.
        for(int d=1;d<=3 && d+1<samples;d++){
            int i=Math.floorMod(age-d,CAPACITY)*3;
            if(!fresh[i/3])break;
            double f=project(rx-a,ry-b,rz-c,positions[i]-a,positions[i+1]-b,positions[i+2]-c);
            if(f>=0)return d-1+f;
            a=positions[i];b=positions[i+1];c=positions[i+2];
        }
        if(steps>0){
            double f=project(rx-x,ry-y,rz-z,tx-x,ty-y,tz-z);
            if(f>=0)return -f*steps;
        }
        return NO_MATCH;
    }

    private static double project(double x,double y,double z,double u,double v,double w){
        double length=u*u+v*v+w*w;
        if(!(length>0))return -1;
        double f=Math.clamp((x*u+y*v+z*w)/length,0,1);
        if(!far(x-u,y-v,z-w,.001))return 1;
        return far(x-f*u,y-f*v,z-f*w,.001)?-1:f;
    }

    public static final int NO_MATCH=Integer.MIN_VALUE;

    /** Empty when the tracker is stale or no safe correction is available. */
    public Vec estimate(int now,double delay,int trackedSince,double px,double py,double pz){
        int earlier=(int)Math.ceil(Math.max(0,delay));
        if(!Double.isFinite(delay) || delay < -steps || delay>3 || samples<2 || age!=now ||
                now-earlier<=trackedSince || earlier>samples-2 ||
                far(px-ax,py-ay,pz-az,STEP_LIMIT))return null;
        int i=Math.floorMod(now-earlier,CAPACITY)*3;
        if(!fresh[i/3])return null;
        double a=positions[i],b=positions[i+1],c=positions[i+2];
        if(delay<0){
            double f=-delay/steps;
            a+=(tx-a)*f;b+=(ty-b)*f;c+=(tz-c)*f;
        }else if(earlier>delay){
            int j=(i+3)%positions.length;
            double f=earlier-delay;
            a+=(positions[j]-a)*f;b+=(positions[j+1]-b)*f;c+=(positions[j+2]-c)*f;
        }
        if(far(px-a,py-b,pz-c,MAX_OFFSET) || !far(px-a,py-b,pz-c,.0005))return null;
        return new Vec(a,b,c);
    }
}
