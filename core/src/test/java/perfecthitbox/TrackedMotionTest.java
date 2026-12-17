package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TrackedMotionTest {
    private final TrackedMotion path=new TrackedMotion();

    private void tick(int age,double x,double destination){
        path.advance(age,x,1,2,destination,1,2,0,0);
    }
    private void firstMove(){
        tick(1,0,0);
        tick(2,.1,0);
        tick(3,.2,0);
        tick(4,.3,.3);
    }
    @Test void choosesTimeByPhaseBeforeIntersection(){
        firstMove();
        tick(5,.4,.3);
        assertEquals(1,path.align(.1,1,2));
        assertEquals(0,path.align(.2,1,2));
        assertEquals(2,path.align(0,1,2));
        assertEquals(.1,path.estimate(5,1,0,.5,1,2).x(),1e-8);
        assertEquals(.2,path.estimate(5,0,0,.5,1,2).x(),1e-8);
        tick(6,.5,.3);
        assertEquals(.3,path.estimate(6,0,0,.6,1,2).x(),1e-8);
        assertEquals(2,path.align(.1,1,2));
        tick(7,.6,.6);
        assertEquals(0,path.align(.4,1,2));
        assertEquals(.4,path.estimate(7,0,0,.7,1,2).x(),1e-8);
    }
    @Test void interruptedInterpolationRequiresAPointOnTheTransmittedPath(){
        firstMove();
        tick(5,.4,.3);
        double d=path.align(.13,1.0001,2);
        assertEquals(.7,d,1e-8);
        var estimate=path.estimate(5,d,0,.5,1,2);
        assertEquals(.13,estimate.x(),1e-8);
        assertEquals(1,estimate.y());
        assertEquals(-.5,path.align(.25,1,2),1e-8);
        assertEquals(TrackedMotion.NO_MATCH,path.align(.13,1.01,2));
        assertNull(path.estimate(5,Double.NaN,0,.5,1,2));
    }
    @Test void partialMoveRestartsAtInterpolatedPoint(){
        firstMove();
        tick(5,.4,.4);
        assertEquals(.2,path.estimate(5,0,0,.5,1,2).x(),1e-8);
    }
    @Test void rejectsUnknownSamplesAndUnobservedHistory(){
        firstMove();
        assertNull(path.estimate(4,0,4,.4,1,2));
        assertNull(path.estimate(4,-3,0,.4,1,2));
        assertEquals(-2,path.align(.30012,1,2));
        assertEquals(.3,path.estimate(4,-2,0,.4,1,2).x(),1e-8);
        assertNull(path.estimate(4,3,0,.4,1,2));
        assertNull(path.estimate(5,0,0,.4,1,2));
        assertNull(path.estimate(4,0,0,1.2,1,2));
        assertNull(path.estimate(4,0,0,Double.NaN,1,2));
        assertEquals(TrackedMotion.NO_MATCH,path.align(Double.NaN,1,2));
        assertEquals(TrackedMotion.NO_MATCH,path.align(.3011,1,2));
        path.reset();
        assertEquals(TrackedMotion.NO_MATCH,path.align(.1,1,2));
        assertNull(path.estimate(4,0,0,.4,1,2));
    }
    @Test void invalidatesOnJumpGapOrNonFiniteCoordinate(){
        firstMove();
        tick(5,1.2,.3);
        assertEquals(TrackedMotion.NO_MATCH,path.align(.1,1,2));
        tick(7,1.3,1.3);
        assertNull(path.estimate(7,0,0,1.4,1,2));
        tick(8,1.4,Double.NaN);
        assertNull(path.estimate(8,0,0,1.5,1,2));
    }
    @Test void stationaryOrStaleSamplesDoNotMoveTheHitbox(){
        firstMove();
        for(int i=5;i<=10;i++)tick(i,.3,.3);
        assertNull(path.estimate(10,0,0,.3,1,2));
        assertNull(path.estimate(10,0,0,.4,1,2));
    }
}
