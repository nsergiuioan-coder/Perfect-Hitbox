package perfecthitbox;

import java.util.Arrays;

/** A periodic timeline shifted by a fixed number of ticks per entity ID.
 * The reference is captured at ID zero, starting at entity age one. */
public record IdMotion(double period,int stride) {
    public static final int MIN_PERIOD=6, MAX_PERIOD=49, MAX_STRIDE=16;
    private static final int[] IDS={1,2,3,7,13,31,67,131,257,521,1031,2053,4099};
    private static final int LAST=MotionCurves.TICKS-1;

    public IdMotion {
        if(!(period>=MIN_PERIOD && period<=MAX_PERIOD && stride>=1 && stride<=MAX_STRIDE))
            throw new IllegalArgumentException("Invalid ID motion");
    }

    public static int[] probeIds(){return IDS.clone();}

    public double phase(int id,int elapsed){
        double t=((long)id*stride+elapsed)%period;
        if(t<0)t+=period;
        return t>=period?0:t;
    }

    /** Probe the same geometry at age one on fresh, unregistered entities.
     * The distant IDs resolve fractional periods and the last is held out
     * until the clock has made an independent prediction. */
    public static IdMotion infer(short[][] reference,int[] ids,short[][] probes){
        if(reference==null || reference.length!=LAST+1 || reference[0]==null ||
                ids==null || probes==null || ids.length!=probes.length ||
                ids.length<7 || ids.length>32)return null;
        int size=reference[0].length;
        if(size==0 || size>PoseProfile.MAX_FACES*9)return null;
        for(var row:reference)if(row==null || row.length!=size)return null;
        for(var row:probes)if(row==null || row.length!=size)return null;
        int[] sorted=ids.clone();
        Arrays.sort(sorted);
        if(sorted[0]!=1 || sorted[1]!=2 || sorted[2]!=3 || sorted[sorted.length-1]<512)return null;
        short[][] samples=new short[ids.length][];
        for(int i=0;i<ids.length;i++){
            if(i!=0 && sorted[i]==sorted[i-1])return null;
            samples[Arrays.binarySearch(sorted,ids[i])]=probes[i];
        }

        // Select a moving coordinate per block for the search. All coordinates,
        // including stationary ones, must agree in the final verification.
        int[] axes=new int[Math.min(24,size)],span=new int[axes.length];
        double energy=0;
        for(int j=0;j<size;j++){
            int low=reference[0][j],high=low;
            for(var row:reference){low=Math.min(low,row[j]);high=Math.max(high,row[j]);}
            int band=j*axes.length/size;
            if(high-low>span[band]){span[band]=high-low;axes[band]=j;}
            energy+=(double)(high-low)*(high-low);
        }
        int n=0;
        for(int j=0;j<axes.length;j++)if(span[j]>=16)axes[n++]=axes[j];
        if(n==0)return null;
        axes=Arrays.copyOf(axes,n);
        double motion=0;
        for(var row:samples)motion=Math.max(motion,error(reference,0,row,null));
        if(motion<energy*.01)return null;

        IdMotion best=null;
        for(int stride=1;stride<=MAX_STRIDE;stride++){
            // These three probes must land on exact (uninterpolated) samples.
            if(error(reference,stride,samples[0],null)>energy*1e-5 ||
                    error(reference,2*stride,samples[1],null)>energy*1e-5 ||
                    error(reference,3*stride,samples[2],null)>energy*1e-5)continue;
            var candidate=new Fit(reference,sorted,samples,axes,stride).solve(energy);
            if(candidate==null)continue;
            if(best!=null){
                // Whole periods of stride are equivalent at every integer ID.
                double cycles=(stride-best.stride)/best.period;
                if(Math.abs(cycles-Math.rint(cycles))>1e-8)return null;
            }else best=candidate;
        }
        return best;
    }

    private record Fit(short[][] ref,int[] ids,short[][] samples,int[] axes,int stride){
        private double score(double frequency,int count){
            double p=1/frequency;
            double e=error(ref,p,ref[0],axes)+error(ref,LAST-p,ref[LAST],axes);
            for(int i=3;i<count;i++)e+=error(ref,((long)ids[i]*stride)%p,samples[i],axes);
            return e;
        }

        // Search in cycles/tick. Grid spacing limits phase error at the
        // farthest included probe, even for short periods or large strides.
        private double search(double lo,double hi,int count,int steps){
            double best=lo,min=Double.POSITIVE_INFINITY;
            for(int i=0;i<=steps;i++){
                double f=lo+(hi-lo)*i/steps;
                double e=score(f,count);
                if(e<min){min=e;best=f;}
            }
            return best;
        }

        IdMotion solve(double energy){
            double lo=1.0/MAX_PERIOD,hi=1.0/MIN_PERIOD;
            int count=3;
            while(count<ids.length-1 && ids[count]<=31)count++;
            if(count<5)return null;
            double horizon=Math.max(LAST,ids[count-1]*stride);
            int steps=(int)Math.ceil((hi-lo)*128*horizon);
            double f=search(lo,hi,count,steps),radius=(hi-lo)/steps;
            for(;;){
                f=search(Math.max(lo,f-radius),Math.min(hi,f+radius),count,96);
                radius=radius/48;
                f=search(Math.max(lo,f-radius),Math.min(hi,f+radius),count,48);
                if(count==ids.length)break;
                if(count==ids.length-1 && error(ref,((long)ids[count]*stride)%(1/f),
                        samples[count],null)>energy*.0009)return null;
                radius=.025/horizon;
                horizon=(double)ids[count++]*stride;
            }
            // A multiple of a short cycle also matches all probes. Prefer the
            // fundamental period if it reproduces the entire captured clip.
            double p=Math.clamp(1/f,(double)MIN_PERIOD,MAX_PERIOD);
            for(int d=(int)(p/MIN_PERIOD);d>=1;d--){
                double candidate=p/d;
                double integer=Math.rint(candidate);
                if(Math.abs(candidate-integer)<.001){
                    var exact=new IdMotion(integer,stride);
                    if(matches(exact,energy*1e-7))return exact;
                }
                var clock=new IdMotion(candidate,stride);
                if(matches(clock,energy*(d==1?.0009:.00005)))return clock;
            }
            return null;
        }

        private boolean matches(IdMotion clock,double limit){
            for(int i=0;i<ids.length;i++)
                if(error(ref,clock.phase(ids[i],0),samples[i],null)>limit)return false;
            // A one-shot animation can accidentally resemble a cycle at its
            // endpoints. Check the entire overlap, in both directions.
            for(int t=0;t<=LAST;t++){
                if((t==0 || t+clock.period<=LAST) && error(ref,t+clock.period,ref[t],null)>limit)return false;
                if((t==LAST || t-clock.period>=0) && error(ref,t-clock.period,ref[t],null)>limit)return false;
            }
            return true;
        }
    }

    // Four consecutive samples give sub-tick precision without assuming
    // a specific waveform, skeleton, or axis of rotation.
    private static double error(short[][] ref,double t,short[] target,int[] axes){
        int k=Math.clamp((int)Math.floor(t)-1,0,LAST-3);
        double x=t-k;
        double a=-(x-1)*(x-2)*(x-3)/6,b=x*(x-2)*(x-3)/2,
            c=-x*(x-1)*(x-3)/2,d=x*(x-1)*(x-2)/6;
        double sum=0;
        int size=axes==null?target.length:axes.length;
        for(int j=0;j<size;j++){
            int i=axes==null?j:axes[j];
            double v=a*ref[k][i]+b*ref[k+1][i]+c*ref[k+2][i]+d*ref[k+3][i]-target[i];
            sum+=v*v;
        }
        return sum;
    }
}
