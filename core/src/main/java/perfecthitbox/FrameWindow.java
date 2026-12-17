package perfecthitbox;

/** Per-connection echo history. All calls run on the server thread.
 * Only server-issued markers can contribute a tick to the history. */
public final class FrameWindow {
    private static final int WINDOW=16, HISTORY=12, MAX_AGE=4, MAX_GAP=3;
    private final long[] first=new long[WINDOW], repeat=new long[WINDOW];
    private final int[] ticks=new int[HISTORY];
    private final int[] sequence=new int[64];
    private int sequenceSize,cursor;
    private int latest,issued,count,lastConfirmed,lastReceipt,atReceipt;
    private boolean repeated,quota;
    private int quotaTick;

    /** Supply two fresh random tokens for each consecutive server tick. */
    public void issue(int tick,long firstToken,long repeatToken){
        if(firstToken==repeatToken || contains(firstToken) || contains(repeatToken))
            throw new IllegalArgumentException("Frame tokens must be distinct");
        if(issued>0 && tick!=latest+1)issued=count=sequenceSize=0;
        latest=tick;
        int i=tick & (WINDOW-1);
        first[i]=firstToken;
        repeat[i]=repeatToken;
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
            if(gap>MAX_GAP || now-lastReceipt>MAX_GAP)count=sequenceSize=0;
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
        if(count<3 || !Double.isFinite(rttTicks) || rttTicks<0 || rttTicks>3)return null;
        int age=now-ticks[count-1], since=now-lastReceipt;
        if(since<0 || since>1 || age<0 || age>MAX_AGE || Math.abs(age-rttTicks)>1.25)return null;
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
