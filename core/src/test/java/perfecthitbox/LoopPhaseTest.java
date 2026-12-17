package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class LoopPhaseTest {
    @Test void playsRecordedLoopBeforeWrappingAndKeepsStartupOutOfInterpolation(){
        var track=new MotionCurves(1,20,2,25,new short[25][1],new short[9][9],1,4095,false,null);
        assertEquals(0,track.phase(0,1));
        assertEquals(1,track.phase(1,1));
        assertEquals(41,track.phase(41,1));
        assertEquals(48,track.phase(48,1));
        assertEquals(21,track.phase(61,1));
        assertEquals(2,track.phase(62,1));
        assertEquals(1,track.phase(22,2));
    }
    @Test void doesNotReadBeyondShortCaptureForLateLoop(){
        var track=new MotionCurves(5,46,4,13,new short[13][1],new short[9][9],1,4095,false,null);
        assertEquals(5,track.phase(51,1));
    }
}
