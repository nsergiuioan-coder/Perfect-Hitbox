package perfecthitbox;

/** Render-thread time allowance for detached model recording. Reclaim a
 * portion of spare time only after several frames at an explicit FPS cap. */
public final class RecordingBudget {
    private static final long MAX_DEBT=5_000_000L, NORMAL=240_000L, MAX_SPARE=2_000_000L;
    private long credit,previous;
    private int steady,limit;

    public void reset(){
        credit=previous=steady=limit=0;
    }

    public long begin(long now,long renderTime,int fpsLimit,boolean vsync){
        long dt=now-previous;
        previous=now;
        if(dt<=0 || dt>100_000_000L || fpsLimit!=limit){
            steady=0;
            credit=Math.min(0,credit);
        }
        limit=fpsLimit;
        long baseline=Math.clamp(dt,0L,50_000_000L)/85;
        long extra=0;
        if(fpsLimit>=10 && fpsLimit<260 && renderTime>0){
            long period=1_000_000_000L/fpsLimit;
            // Do not mistake unrelated frame stalls for spare render time.
            // With VSync a capped frame may arrive on the next refresh.
            // Use a bounded two-refresh interval only when the renderer is
            // consistently light. Never spend the whole observed interval.
            boolean normal=dt>=period*4/5 && dt<=period*11/10;
            boolean second=vsync && dt>=period*17/10 && dt<=period*5/2 && renderTime<=period/3;
            if((normal || second) && renderTime<=period/2){
                if(steady<5)steady++;
                if(steady==5)extra=Math.min(MAX_SPARE,Math.min(dt/27,(period-renderTime)/6));
            }else steady=0;
        }else steady=0;
        credit=Math.min(NORMAL+extra,credit+baseline+extra);
        return credit<85_000L?0:credit;
    }

    public void charge(long cost){
        credit=Math.max(-MAX_DEBT,credit-Math.clamp(cost,0L,MAX_DEBT+NORMAL+MAX_SPARE));
    }
}
