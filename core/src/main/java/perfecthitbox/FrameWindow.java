package perfecthitbox;

/** Per-connection echo history. All calls run on the server thread.
 * Only server-issued markers can contribute a tick to the history. */
public final class FrameWindow {
    // Repeated destination changes can restart interpolation every tick.
    // Six extra already-confirmed samples reduce residual error by (2/3)^6.
    // The token window, maximum receipt age and attack TTL remain unchanged.
    private static final int WINDOW=16, HISTORY=18, MAX_AGE=4, MAX_GAP=3;
    private final long[] first=new long[WINDOW], repeat=new long[WINDOW];
    private final long[] issuedNanos=new long[WINDOW];
    private final long[] roundTrips=new long[3];
    private int measured;
    private boolean timed;
    private final int[] ticks=new int[HISTORY];
    private final int[] sequence=new int[64];
    private int sequenceSize,cursor;
    private int latest,issued,count,lastConfirmed,lastReceipt,atReceipt;
    private boolean repeated,quota;
    private int quotaTick;

    /** Supply two fresh random tokens for each consecutive server tick. */
    public void issue(int tick,long firstToken,long repeatToken){
        issue(tick,firstToken,repeatToken,0);
    }
    public void issue(int tick,long firstToken,long repeatToken,long nanos){
        if(firstToken==repeatToken || contains(firstToken) || contains(repeatToken))
            throw new IllegalArgumentException("Frame tokens must be distinct");
        if(issued>0 && tick!=latest+1)issued=count=sequenceSize=measured=0;
        latest=tick;
        int i=tick & (WINDOW-1);
        first[i]=firstToken;
        repeat[i]=repeatToken;
        issuedNanos[i]=nanos;
        if(issued<WINDOW)issued++;
    }

    private boolean contains(long token){
        for(int n=0;n<issued;n++){
            int i=(latest-n) & (WINDOW-1);
            if(first[i]==token || repeat[i]==token)return true;
        }
        return false;
    }

    /** A repeat advances the observer by one step while retaining the same
     * marker. A subsequent first echo permanently closes the previous marker. */
    public boolean acknowledge(int now,long token){
        return acknowledge(now,token,0);
    }
    public boolean acknowledge(int now,long token,long nanos){
        timed=false;
        if(atReceipt>0 && now-lastReceipt<0)return false;
        if(now==lastReceipt && atReceipt>=2){
            // Short history still describes real positions. The number of
            // observer steps since spawn is no longer known.
            quota=true;
            quotaTick=now;
            return false;
        }
        for(int n=0;n<issued;n++){
            int tick=latest-n, age=now-tick;
            if(age>MAX_AGE)break;
            if(age<0)continue;
            int i=tick & (WINDOW-1);
            boolean again=repeat[i]==token;
            if(!again && first[i]!=token)continue;
            // Losing the reconstruction history must not reopen an old tick.
            int gap=atReceipt==0?1:tick-lastConfirmed;
            if(again ? count==0 || gap!=0 || repeated : gap<=0)return false;
            if(gap>MAX_GAP || now-lastReceipt>MAX_GAP)count=sequenceSize=measured=0;
            // Only unique server challenges measure time. Never use a
            // repeat or the attack itself as another round trip.
            if(!again){
                long elapsed=nanos-issuedNanos[i];
                if(issuedNanos[i]==0 || nanos==0 || elapsed<0 || elapsed>=200_000_000L)measured=0;
                else{
                    roundTrips[0]=roundTrips[1];
                    roundTrips[1]=roundTrips[2];
                    roundTrips[2]=elapsed;
                    measured=Math.min(3,measured+1);
                    timed=true;
                }
            }
            if(count==HISTORY){
                count--;
                System.arraycopy(ticks,1,ticks,0,count);
            }
            ticks[count++]=tick;
            sequence[cursor++ & 63]=tick;
            if(sequenceSize<sequence.length)sequenceSize++;
            lastConfirmed=tick;
            repeated=again;
            atReceipt=now==lastReceipt?atReceipt+1:1;
            lastReceipt=now;
            return true;
        }
        return false;
    }

    /** Return a chronological snapshot only while both clocks agree. */
    public int[] history(int now,double rttTicks){
        return history(now,rttTicks,-1);
    }

    /** While the independent ping clock is warming up, three distinct fast
     * marker round trips can establish local interpolation with zero network
     * allowance. Only the newest first receipt can use this path. */
    public double measuredDelay(int receipt){
        if(!timed || measured<3 || count<3 || receipt!=lastReceipt || repeated ||
                quota && receipt-quotaTick>=0 && receipt-quotaTick<3)return TrackedMotion.NO_MATCH;
        long min=Math.min(roundTrips[0],Math.min(roundTrips[1],roundTrips[2]));
        long max=Math.max(roundTrips[0],Math.max(roundTrips[1],roundTrips[2]));
        if(min>=50_000_000L || max-min>40_000_000L)return TrackedMotion.NO_MATCH;
        return 0;
    }

    /** Tick ages round down near a boundary. Only the server's own timed
     * first receipt of a marker can corroborate an early arrival. Never
     * rescue an older-than-estimated, repeated or excess reply. */
    public int[] history(int now,double rttTicks,long sameTickNanos){
        if(count<3 || !Double.isFinite(rttTicks) || rttTicks<0 || rttTicks>3)return null;
        int age=now-ticks[count-1], since=now-lastReceipt;
        if(since<0 || since>1 || age<0 || age>MAX_AGE)return null;
        if(Math.abs(age-rttTicks)>1.25){
            if(since!=0 || repeated || (quota && quotaTick==now))return null;
            long actual;
            if(age==0 && latest-now>=0 && latest-now<=1 && atReceipt==1 &&
                    sameTickNanos>=0 && sameTickNanos<50_000_000L){
                actual=sameTickNanos;
            }else if(age==1 && timed && roundTrips[2]>=50_000_000L && roundTrips[2]<=rttTicks*50_000_000L){
                // Two distinct challenges may return in one tick. Only the
                // most recent valid one is armed. Its original issue time
                // remains in the per-token ring across intervening sends.
                actual=roundTrips[2];
            }else return null;
            if(Math.abs(actual-rttTicks*50_000_000L)>40_000_000L)return null;
        }
        return java.util.Arrays.copyOf(ticks,count);
    }

    /** TCP preserves order, but the arm and the attack may be processed
     * on opposite sides of a tick boundary. Never extend the receipt TTL. */
    public static boolean freshAttack(int now,int armedAt,int receivedAt,long sinceReceipt,long sinceArm){
        int gap=now-armedAt;
        return gap>=0 && gap<=1 && armedAt-receivedAt>=0 && now-receivedAt<=2 &&
            sinceArm>=0 && sinceArm<=50_000_000L && sinceReceipt>=sinceArm && sinceReceipt<=95_000_000L;
    }

    /** One completed client tick per confirmed update, including legitimate
     * repeats. Only refine the server estimate by a single animation step. */
    public int observedPhase(int since,int estimated){
        if(estimated<0 || estimated>=49 || sequenceSize<3 || quota && quotaTick-since>=0)return estimated;
        int n=0;
        while(n<sequenceSize && sequence[(cursor-1-n)&63]-since>=0)n++;
        // Pairing and the first end-of-tick marker need not be flushed
        // together. Accept only the same one-tick offset as walkFrames.
        if(n==0 || sequence[(cursor-n)&63]-since>1)return estimated;
        return Math.abs(n-1-estimated)<=1?n-1:estimated;
    }

    /** Same ordered receipts as the short movement history, back to spawn.
     * Never guess the accumulated limb phase after a history discontinuity. */
    public int[] walkFrames(int since,int elapsed){
        if(elapsed<0 || elapsed>=MotionCurves.TICKS || quota && quotaTick-since>=0)return null;
        int n=0;
        while(n<sequenceSize && sequence[(cursor-1-n)&63]-since>=0)n++;
        if(n<3 || Math.abs(n-1-elapsed)>1 || sequence[(cursor-n)&63]-since>1)return null;
        int[] result=new int[n];
        for(int i=0;i<n;i++)result[i]=sequence[(cursor-n+i)&63];
        return result;
    }
}
