package perfecthitbox;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RemoteAnimationTest {
    @Test void firstRecordedSampleIsTheFirstClientTickEvenForAnOldMob() {
        assertEquals(0,RemoteAnimation.phase(400,400,0).elapsed());
        assertEquals(0,RemoteAnimation.phase(400,401,0).elapsed());
        assertEquals(1,RemoteAnimation.phase(400,402,0).elapsed());
        assertEquals(0,RemoteAnimation.phase(402,403,0).elapsed());
    }

    @Test void subtractTheRoundTripOnceAndRoundToTheNearestRecordedTick() {
        assertEquals(9,RemoteAnimation.phase(30,40,.49).elapsed());
        assertEquals(8,RemoteAnimation.phase(30,40,.50).elapsed());
        assertEquals(7,RemoteAnimation.phase(30,40,2).elapsed());
    }

    @Test void neverRewindPastPairingOrMoreThanThreeTicks() {
        assertEquals(0,RemoteAnimation.phase(50,52,3).elapsed());
        assertEquals(6,RemoteAnimation.phase(50,60,400).elapsed());
        assertEquals(0,RemoteAnimation.phase(50,2,1).elapsed());
    }

    @Test void unknownTimingUsesTheCurrentTrackedPhase() {
        assertEquals(9,RemoteAnimation.phase(50,60,Double.NaN).elapsed());
        assertEquals(9,RemoteAnimation.phase(50,60,Double.POSITIVE_INFINITY).elapsed());
        assertEquals(9,RemoteAnimation.phase(50,60,TrackedMotion.NO_MATCH).elapsed());
    }

    @Test void bothClocksAdvanceBeforeTheFirstAttackWithoutSearchingOtherFrames() throws IOException {
        var frames=new short[PoseProfile.FRAMES][MotionCurves.TICKS][];
        for(var angle:frames)for(int t=0;t<angle.length;t++){
            short x=(short)(t==2?0:8190);
            angle[t]=new short[]{x,0,0,(short)(x+4095),0,0,x,4095,0};
        }
        var ray=new Ray(new Vec(.25,.25,1),new Vec(0,0,-1),2);
        for(boolean age:new boolean[]{false,true}){
            var profile=PoseProfile.read(MotionCurves.encode(frames,true,age?12:1,0));
            assertEquals(age,profile.followsAge());
            var first=RemoteAnimation.phase(100,105,2);
            assertEquals(1,first.firstUpdate());
            assertEquals(1,profile.distance(ray,1,1,0,0,0,first.elapsed(),first.firstUpdate()));
            var next=RemoteAnimation.phase(100,106,2);
            assertEquals(Double.POSITIVE_INFINITY,profile.distance(ray,1,1,0,0,0,next.elapsed(),next.firstUpdate()));
            assertEquals(first,RemoteAnimation.phase(100,105,2));
        }
    }
}
