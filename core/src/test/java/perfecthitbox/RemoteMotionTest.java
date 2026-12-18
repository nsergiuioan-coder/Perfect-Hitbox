package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RemoteMotionTest {
    @Test void rapidRequiresRecentContinuousTravelBeyondOneSmoothStep(){
        var m=new RemoteMotion();
        for(int i=1;i<=4;i++)m.record(i,.0625*i,0,0,0,0,0,0,0);
        assertFalse(m.rapid(4));
        m.record(5,.375,0,0,0,0,0,0,0);
        assertFalse(m.rapid(5));
        m.record(6,.5,0,0,0,0,0,0,0);
        assertTrue(m.rapid(6));
        assertTrue(m.rapid(7));
        assertFalse(m.rapid(8));
        m.record(7,3,0,0,3,0,0,0,0);
        assertFalse(m.rapid(7));
    }

    private static RemoteMotion lane(){
        RemoteMotion motion=new RemoteMotion();
        for(int i=1;i<=9;i++){
            double x=i>=7?.6:i>=4?.3:0;
            motion.record(i,x,0,0,x,0,0,0,0);
        }
        return motion;
    }
    @Test void earlyUpdatesAreLimitedToSmoothTravelWithAllObserversOptedIn(){
        assertTrue(RemoteMotion.catchUp(3,2,2,.30*.30));
        assertFalse(RemoteMotion.catchUp(3,2,1,.30*.30));
        assertFalse(RemoteMotion.catchUp(3,0,0,.30*.30));
        assertFalse(RemoteMotion.catchUp(1,1,1,.30*.30));
        assertFalse(RemoteMotion.catchUp(20,1,1,.30*.30));
        assertFalse(RemoteMotion.catchUp(3,1,1,.25*.25));
        assertFalse(RemoteMotion.catchUp(3,1,1,.71*.71));
        assertFalse(RemoteMotion.catchUp(3,1,1,Double.NaN));
    }

    @Test void frequentDestinationsKeepTheConfirmedWalkAfterHistoryRollsOver(){
        var m=new RemoteMotion();
        var window=new FrameWindow();
        for(int i=0;i<36;i++){
            double x=i*.30;
            m.record(i,x,0,0,x,0,0,0,0);
            window.issue(i,2L*i,2L*i+1);
            assertTrue(window.acknowledge(i,2L*i));
            if(i<12)continue;
            var position=m.confirmed(i,0,window.history(i,0),x,0,0,1,0);
            assertNotNull(position);
            assertNotNull(m.walk(i,0,window.walkFrames(0,i),x,0,0,1,false,position));
        }
    }

    @Test void stepsOnlyWhenObserverAdvances(){
        var m=lane();
        assertEquals(.4,m.estimate(9,1,new int[]{1,2,3,4,5,6,7},.6,0,0).x(),1e-8);
        assertEquals(.5,m.estimate(9,1,new int[]{2,3,4,5,6,7,7},.6,0,0).x(),1e-8);
        assertEquals(.4,m.estimate(9,1,new int[]{1,2,3,4,5,6,8},.6,0,0).x(),1e-8);
    }

    @Test void echoedRepeatAndSplitInputUseOneOriginAndAnimationPhase(){
        // A 3-tick trip, a repeated marker and 2 ticks between receipt and
        // attack. The observer advanced seven times, although it only saw
        // six distinct markers. A superseded marker cannot be reused.
        var window=new FrameWindow();
        var motion=new RemoteMotion();
        for(int tick=183;tick<=193;tick++){
            window.issue(tick,2L*tick,2L*tick+1);
            double x=tick<186?0:tick<189?.54:.72;
            motion.record(tick,x,0,0,x,0,0,0,0);
            if(tick>=186 && tick<=191){
                assertTrue(window.acknowledge(tick,2L*(tick-3)));
                if(tick==187)assertTrue(window.acknowledge(tick,2L*184+1));
            }
        }
        assertFalse(window.acknowledge(191,2L*187+1));
        int[] history=window.history(191,3);
        assertArrayEquals(new int[]{183,184,184,185,186,187,188},history);
        assertEquals(6,window.observedPhase(183,7));
        assertTrue(FrameWindow.freshAttack(193,192,191,85_000_000L,15_000_000L));
        var replay=motion.adjudicate(193,183,history,.72,0,0,.85,3,191);
        assertEquals(.54,replay.position().x(),1e-8);
        assertTrue(motion.adjudicate(193,183,history,.72,0,0,.85,3,190).rejected());
    }

    @Test void exactTravelCeilingStillAppliesAfterAValidReceipt(){
        var motion=new RemoteMotion();
        for(int tick=1;tick<=16;tick++){
            double x=tick<=10?0:.2*(tick-10);
            motion.record(tick,x,0,0,tick<=12?0:x,0,0,0,0);
        }
        int[] history={1,2,3,4,5,6,7,8,9,10,11,12};
        assertEquals(0,motion.adjudicate(16,1,history,1.25,0,0,.85,3,15).position().x());
        var above=motion.adjudicate(16,1,history,1.25409,0,0,.85,3,15);
        assertTrue(above.rejected());
        assertNull(above.position());
    }
    @Test void vetoStaleAndUntrackedSamples(){
        var m=lane();
        assertEquals(new Vec(.6,0,0),m.estimate(9,1,new int[]{3,4,5,6,7,8,9},.6,0,0));
        int[] frames={1,2,3,4,5,6,7};
        assertNull(m.estimate(9,6,frames,.6,0,0));
        assertNull(m.estimate(11,1,frames,.6,0,0));
        assertNull(m.estimate(9,1,frames,2,0,0));
        assertNull(m.estimate(9,1,frames,Double.NaN,0,0));
        m.reset();
        assertNull(m.estimate(9,1,frames,.6,0,0));
    }
    @Test void discontinuityClearsHistory(){
        var m=lane();
        m.record(10,4,0,0,4,0,0,0,0);
        assertNull(m.estimate(10,1,new int[]{6,7,8,9,10},4,0,0));
    }
    @Test void largeBodiesRequireContinuousSlowTravel(){
        var m=new RemoteMotion();
        for(int i=1;i<=12;i++)m.record(i,.18*i,0,0,.54*(i/3),0,0,0,0);
        int[] f={1,2,3,4,5,6,7,8};
        assertNull(m.estimate(12,1,f,2.16,0,0,.9));
        assertEquals(1.08,m.estimate(12,1,f,2.16,0,0,2).x(),1e-8);
        assertNull(m.estimate(12,1,f,2.40,0,0,2));
        m.record(13,2.5,0,0,2.16,0,0,0,0);
        assertNull(m.estimate(13,1,new int[]{3,4,5,6,7,8,9},2.5,0,0,3));
    }
    @Test void verifiedReceiptSeparatesInterpolationFromNetworkTravel(){
        var m=new RemoteMotion();
        for(int i=1;i<=16;i++)m.record(i,.18*i,0,0,.54*(i/3),0,0,0,0);
        int[] f={1,2,3,4,5,6,7,8,9,10,11,12};
        assertEquals(1.8,m.confirmed(16,1,f,2.88,0,0,.9,3).x(),1e-8);
        assertFalse(m.adjudicate(16,1,f,2.88,0,0,.9,3).rejected());
        assertTrue(m.adjudicate(16,1,f,2.88,0,0,.9,1).rejected());
        assertTrue(m.adjudicate(16,1,new int[]{5,6,7,8,9,10,11,12},2.88,0,0,.9,3).rejected());
        assertFalse(m.adjudicate(16,1,new int[]{11,12},2.88,0,0,.9,3).rejected());
        assertNull(m.adjudicate(16,1,new int[]{11,12},2.88,0,0,.9,3).position());
        assertNull(m.estimate(16,1,f,2.88,0,0,.9));
        assertNull(m.confirmed(16,1,f,2.88,0,0,.9,1));
        assertNull(m.confirmed(16,1,f,2.88,0,0,.9,Double.NaN));
        assertNull(m.confirmed(16,1,new int[]{5,6,7,8,9,10,11,12},2.88,0,0,.9,3));
        assertNull(m.confirmed(16,1,f,3.2,0,0,.9,3));
        // One bounded extra tick after the recorded position is not part
        // of the network delay, but still counts against absolute reach.
        assertEquals(1.8,m.confirmed(16,1,f,3.04,0,0,.9,3).x(),1e-8);
        assertNull(m.confirmed(16,1,f,3.08,0,0,.9,3));
        // Even a slow target cannot exceed the physical travel limit.
        m.reset();
        for(int i=1;i<=16;i++)m.record(i,.24*i,0,0,.24*i,0,0,0,0);
        assertNull(m.confirmed(16,1,f,3.84,0,0,.9,3));
        m.reset();
        for(int i=1;i<=12;i++)m.record(i,.14*i,0,0,.66,0,0,0,0);
        assertNull(m.confirmed(12,1,f,1.68,0,0,.9,0));
    }
    @Test void verifiedReceiptSeparatesSchedulingWithoutExtendingSpatialBounds(){
        var m=new RemoteMotion();
        for(int i=1;i<=17;i++)m.record(i,.16*i,0,0,.48*(i/3),0,0,0,0);
        int[] f={1,2,3,4,5,6,7,8,9,10,11,12};
        // Marker at 12, receipt at 15, attack at 17. Live drift is 1.12.
        var replay=m.adjudicate(17,1,f,2.72,0,0,.85,3,15);
        assertEquals(1.6,replay.position().x(),1e-8);
        assertNotNull(m.walk(17,1,f,2.72,0,0,.85,false,replay.position(),15));
        assertNull(m.walk(17,1,f,2.72,0,0,.85,false,replay.position()));
        assertNull(m.confirmed(17,1,f,2.72,0,0,.85,3));
        assertTrue(m.adjudicate(17,1,f,2.72,0,0,.85,3,14).rejected());
        assertTrue(m.adjudicate(17,1,f,2.72,0,0,.85,3,18).rejected());
        assertTrue(m.adjudicate(17,1,f,2.72,0,0,.85,2,15).rejected());
        assertTrue(m.adjudicate(17,1,f,2.91,0,0,.85,3,15).rejected());
        assertTrue(m.adjudicate(18,1,f,2.72,0,0,.85,3,16).rejected());
        m.reset();
        for(int i=1;i<=17;i++)m.record(i,.19*i,0,0,.19*i,0,0,0,0);
        assertTrue(m.adjudicate(17,1,f,3.23,0,0,.85,3,15).rejected());
    }

    @Test void largeCorrectionCannotBorrowAnEarlierJump(){
        var m=new RemoteMotion();
        double[] x={0,0,0,.69,.94,1.19,1.44,1.69,1.94};
        for(int i=0;i<x.length;i++)m.record(i+1,x[i],0,0,x[i],0,0,0,0);
        assertNull(m.estimate(9,1,new int[]{1,2,3,4,5,6,7},1.94,0,0,2));
    }
}
