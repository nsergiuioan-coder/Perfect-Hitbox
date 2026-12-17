package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RemoteMotionTest {
    private static RemoteMotion lane(){
        RemoteMotion motion=new RemoteMotion();
        for(int i=1;i<=9;i++){
            double x=i>=7?.6:i>=4?.3:0;
            motion.record(i,x,0,0,x,0,0,0,0);
        }
        return motion;
    }
    @Test void stepsOnlyWhenObserverAdvances(){
        var m=lane();
        assertEquals(.4,m.estimate(9,1,new int[]{1,2,3,4,5,6,7},.6,0,0).x(),1e-8);
        assertEquals(.5,m.estimate(9,1,new int[]{2,3,4,5,6,7,7},.6,0,0).x(),1e-8);
        assertEquals(.4,m.estimate(9,1,new int[]{1,2,3,4,5,6,8},.6,0,0).x(),1e-8);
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
