package perfecthitbox;

import java.io.IOException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RetainedAnglesTest {
    private static short[][][] frames(int ticks){
        short[][][] result=new short[9][ticks][];
        for(int i=0;i<9;i++)for(int t=0;t<ticks;t++){
            short z=(short)(100*i+t);
            result[i][t]=new short[]{0,0,z,4095,0,z,0,4095,z};
        }
        return result;
    }

    @Test void firstOrientationMustPersistOnBothActors(){
        var frames=frames(1);
        int[] ages={1,8,0,1,8},angles={4,0,4,8,0};
        for(int failure=-1;failure<ages.length;failure++){
            var probe=RetainedAngles.probe(frames);
            assertNotNull(probe);
            for(int i=0;i<ages.length;i++){
                assertEquals(ages[i],probe.age());
                assertEquals(angles[i],probe.angle());
                short[] actual=frames[i<2?8:4][0].clone();
                if(i==failure)actual[actual.length-1]++;
                if(probe.observe(actual)){
                    assertEquals(failure<0?4:failure,i);
                    break;
                }
            }
            assertEquals(failure<0,probe.confirmed());
        }
    }

    @Test void skipRigidOrSingleAxisAndStopOnNormalResponse(){
        for(int i:new int[]{0,5,7,8}){
            var frames=frames(1);
            frames[i][0]=frames[4][0];
            assertNull(RetainedAngles.probe(frames));
        }
        var frames=frames(1);
        var probe=RetainedAngles.probe(frames);
        assertTrue(probe.observe(frames[probe.angle()][0]));
        assertFalse(probe.confirmed());
    }

    @Test void preserveFullGeometryAndRejectInvalidBindings() throws IOException {
        var plain=MotionCurves.encode(frames(1),true,0,0);
        var bound=PoseProfile.withInitialAngles(plain);
        var pair=PoseBundle.read(PoseBundle.pack(bound,17,plain));
        assertTrue(pair.base().retainsInitialAngles());
        assertFalse(pair.alternate().retainsInitialAngles());
        var ray=new Ray(new Vec(.2,.2,1),new Vec(0,0,-1),2);
        // The server can still switch back to current angles after a state change.
        assertEquals(1-400./4095,pair.base().distance(ray,1,1,0,0,0),1e-8);
        assertEquals(1-800./4095,pair.base().distance(ray,1,1,0,45,35),1e-8);
        assertThrows(IOException.class,()->PoseProfile.withInitialAngles(bound));
        assertThrows(IOException.class,()->PoseProfile.scaled(bound,3));
        assertThrows(IOException.class,()->PoseProfile.withInitialAngles(PoseProfile.scaled(plain,3)));
        assertThrows(IOException.class,()->PoseProfile.read(Arrays.copyOf(bound,4)));
        assertThrows(IOException.class,()->PoseProfile.withInitialAngles(new byte[PoseProfile.MAX_BYTES]));
        assertThrows(IOException.class,()->PoseProfile.withInitialAngles(MotionCurves.encode(frames(1),false,0,0)));
        var moving=MotionCurves.encode(frames(MotionCurves.TICKS),true,1,0);
        assertThrows(IOException.class,()->PoseProfile.withInitialAngles(moving));
    }
}
