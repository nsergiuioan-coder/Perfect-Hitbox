package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class RiderPoseTest {
    @Test void followsMountUntilHeadTurnsPastThreshold(){
        assertEquals(20f,RiderPose.body(70,20));
        assertEquals(-10f,RiderPose.body(-60,-10));
        assertEquals(12f,RiderPose.body(60,0));
    }
    @Test void limitsHeadTurnAcrossSignedWrap(){
        assertEquals(308f,RiderPose.body(240,0));
        assertEquals(-308f,RiderPose.body(-240,0));
        assertEquals(181f,RiderPose.body(179,-179));
        assertEquals(248f,RiderPose.body(180,0));
    }
}
