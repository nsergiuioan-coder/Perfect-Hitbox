package perfecthitbox;

import java.util.Arrays;
import java.util.function.IntSupplier;

/**
 * One connection, one outstanding vanilla echo. All times are monotonic
 * nanoseconds measured by the server. The network thread records arrivals
 * directly so its measurements don't include the server's next tick.
 */
public final class RemoteTiming {
    private static final long MS=1_000_000L;
    private static final long TIMEOUT=200*MS, MAX_SPREAD=40*MS, STALE=2_500*MS;
    private static final int REQUIRED=3, WINDOW=5;
    private final long[] recent=new long[WINDOW], sorted=new long[WINDOW];
    private int size,nonce;
    private long sent,lastReply;
    private boolean started,pending;
    private double rtt=-1;

    private void clear(){
        size=0;
        rtt=-1;
    }

    private void expire(long now){
        if(pending && now-sent>=TIMEOUT){
            pending=false;
            clear();
        }else if(size>0 && now-lastReply>STALE)clear();
    }

    /** Polled at most once per five server ticks. Slow peers stay at the idle rate. */
    public synchronized Integer begin(long now,IntSupplier ids){
        expire(now);
        long interval=size>0 && size<REQUIRED ? 210*MS : 900*MS;
        if(pending || (started && now-sent<interval))return null;
        nonce=ids.getAsInt();
        sent=now;
        started=pending=true;
        return nonce;
    }

    /** Unmatched and duplicate pongs are never samples and don't consume the probe. */
    public synchronized void pong(int id,long now){
        if(!pending || id!=nonce)return;
        pending=false;
        long elapsed=now-sent;
        if(elapsed<0 || elapsed>=TIMEOUT){
            clear();
            return;
        }
        // Preserve only the contiguous tail that agrees with this pong.
        // Old samples were already mutually consistent. An isolated spike
        // still invalidates the estimate and cannot grant extra rewind.
        int drop=Math.max(0,size+1-WINDOW);
        for(int i=size-1;i>=drop;i--){
            if(Math.abs(recent[i]-elapsed)>MAX_SPREAD){
                drop=i+1;
                break;
            }
        }
        if(drop>0){
            size-=drop;
            System.arraycopy(recent,drop,recent,0,size);
        }
        recent[size++]=elapsed;
        lastReply=now;
        if(size<REQUIRED){rtt=-1;return;}
        System.arraycopy(recent,0,sorted,0,size);
        Arrays.sort(sorted,0,size);
        // Prefer the lower middle sample for an even population.
        rtt=(double)sorted[(size-1)/2]/MS;
    }

    public synchronized int samples(long now){
        expire(now);
        return size;
    }

    /** A negative result means there is no trustworthy current measurement. */
    public synchronized double rttMillis(long now){
        expire(now);
        return rtt;
    }

    /**
     * Tracker updates travel outward and the attack travels back. Count the
     * full RTT once. TrackedMotion already models the interpolation steps.
     * Choose a single delay before any geometry or aim test.
     */
    public double delay(long now){
        double ms=rttMillis(now);
        return ms<0 ? TrackedMotion.NO_MATCH : Math.min(3.0,ms/50.0);
    }
}
