package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RemoteTimingTest {
    private static final long MS=1_000_000L;
    private static final double NONE=TrackedMotion.NO_MATCH;
    private final RemoteTiming clock=new RemoteTiming();
    private int sequence;

    private int send(long ms){
        Integer id=clock.begin(ms*MS,()->++sequence);
        assertNotNull(id);
        return id;
    }

    private void sample(long ms,long rtt){
        clock.pong(send(ms),(ms+rtt)*MS);
    }

    @Test void measuresRoundTripAndLetsTrackerApplyInterpolationExactlyOnce(){
        var path=new TrackedMotion();
        for(int tick=1;tick<=10;tick++){
            double x=(tick-1)*.1, dest=((tick-1)/3)*.3;
            path.advance(tick,x,1,2,dest,1,2,0,0);
        }
        long start=0;
        for(int rtt:new int[]{0,30,60,100,150,165}){
            for(int i=0;i<5;i++)sample(start+1000*i,rtt);
            long now=(start+4300)*MS;
            assertEquals(rtt,clock.rttMillis(now),1e-8);
            double lag=Math.min(3,rtt/50.0);
            assertEquals(lag,clock.delay(now),1e-8);
            Vec estimate=path.estimate(10,clock.delay(now),0,.9,1,2);
            assertNotNull(estimate);
            assertEquals(.7-.1*lag,estimate.x(),1e-8);
            assertNull(path.estimate(10,clock.delay(now),10,.9,1,2));
            start+=5000;
        }
    }

    @Test void isolatesPeersRejectsUnsolicitedRepliesAndRequiresWarmup(){
        var other=new RemoteTiming();
        assertEquals(NONE,clock.delay(0));
        int token=send(0);
        assertNull(clock.begin(20*MS,()->fail("already pending")));
        other.pong(token,25*MS);
        clock.pong(token+1,26*MS);
        assertEquals(0,clock.samples(27*MS));
        assertEquals(0,other.samples(27*MS));
        clock.pong(token,30*MS);
        clock.pong(token,40*MS);
        assertEquals(1,clock.samples(41*MS));
        assertNull(clock.begin(150*MS,()->fail("rate limit")));
        sample(250,30);
        assertEquals(NONE,clock.delay(400*MS));
        sample(500,30);
        assertEquals(.6,clock.delay(540*MS),1e-8);
        assertNull(clock.begin(750*MS,()->fail("steady rate")));
        assertEquals(NONE,other.delay(800*MS));
    }

    @Test void retainsOnlyTheConsecutiveCorroboratedSuffix(){
        // A genuine latency change with overlapping jitter. The last three
        // samples are mutually consistent even though the oldest is not.
        sample(0,40);
        sample(250,46);
        sample(500,65);
        sample(1500,77);
        sample(2500,88);
        assertEquals(3,clock.samples(2630*MS));
        assertEquals(77,clock.rttMillis(2630*MS));
        sample(3500,100);
        sample(4500,112);
        sample(5500,102);
        sample(6500,110);
        sample(7500,70);
        assertEquals(3,clock.samples(7700*MS));
        assertEquals(102,clock.rttMillis(7700*MS));
        sample(8500,59);
        assertEquals(2,clock.samples(8700*MS));
        assertEquals(NONE,clock.delay(8700*MS));
        sample(8750,150);
        assertEquals(1,clock.samples(8950*MS));
        assertEquals(NONE,clock.delay(8950*MS));
    }

    @Test void oneDelayedReplyCannotGrantAdditionalRewind(){
        for(int i=0;i<5;i++)sample(i*1000,60);
        sample(5000,90);
        assertEquals(60,clock.rttMillis(5100*MS),1e-8);
        sample(6000,150);
        assertEquals(1,clock.samples(6200*MS));
        assertEquals(NONE,clock.delay(6200*MS));
        sample(6250,60);
        assertEquals(NONE,clock.delay(6400*MS));
        sample(6500,60);
        sample(6750,60);
        assertEquals(1.2,clock.delay(6900*MS),1e-8);
    }

    @Test void lostLateAndStaleEchoesCannotReuseAValidWindow(){
        sample(0,100);
        sample(250,100);
        sample(500,100);
        assertEquals(2,clock.delay(700*MS),1e-8);
        int missing=send(1500);
        assertEquals(NONE,clock.delay(1700*MS));
        assertEquals(0,clock.samples(1700*MS));
        int next=send(2500);
        clock.pong(missing,2510*MS);
        clock.pong(next,2600*MS);
        sample(2750,100);
        sample(3000,100);
        assertEquals(2,clock.delay(3250*MS),1e-8);
        assertEquals(NONE,clock.delay(6000*MS));
        assertEquals(-1,clock.rttMillis(6000*MS));
    }

    @Test void tracksTenSecondStepsWithJitterAndFailsClosedAtHighLatency(){
        long start=0;
        for(int rtt:new int[]{0,30,60,100,150,250,300,30,0}){
            for(int i=0;i<10;i++){
                long sent=start+1000L*i;
                int measured=Math.max(0,rtt+new int[]{-8,0,5,-4,9}[i%5]);
                sample(sent,measured);
                long check=(sent+400)*MS;
                if(rtt>=250){
                    assertEquals(0,clock.samples(check));
                    assertEquals(NONE,clock.delay(check));
                }else if(i>=4){
                    assertEquals(rtt,clock.rttMillis(check),9);
                    assertEquals(Math.min(3,rtt/50.0),clock.delay(check),.18);
                }
            }
            start+=10000;
        }
    }

    @Test void repeatedInstabilityOrClockErrorIsNotEvidenceForCompensation(){
        for(int i=0;i<8;i++){
            sample(i*1000,i%2==0?25:120);
            assertEquals(NONE,clock.delay((i*1000+150)*MS));
        }
        clock.pong(send(8000),7999*MS);
        assertEquals(0,clock.samples(8000*MS));
    }
}
