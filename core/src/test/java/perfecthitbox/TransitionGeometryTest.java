package perfecthitbox;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TransitionGeometryTest {
    private static Surface triangle(){
        return new Surface(new double[]{0,0,0, 2,0,0, 0,4,0},new int[]{0,1,2});
    }

    @Test void neutralizesEachYawAndHoldsTheFinalPose() throws IOException {
        var samples=new TransitionGeometry();
        Surface last=null;
        for(int tick=1;tick<=49;tick++){
            double depth=(tick-1)/48.;
            // Same local triangle, alternating between +90 and zero body yaw.
            boolean turned=tick%2!=0;
            last=new Surface(turned ? new double[]{-depth,0,0, -depth,0,2, -depth,4,0}
                                     : new double[]{0,0,depth, 2,0,depth, 0,4,depth},new int[]{0,1,2});
            samples.add(tick,last,2,4,turned?90:0);
        }
        byte[] bytes=samples.encode();
        assertTrue(bytes.length<=PoseProfile.MAX_BYTES);
        var profile=PoseProfile.read(bytes);
        assertTrue(profile.moving() && profile.followsAge());
        var ray=new Ray(new Vec(.5,.5,3),new Vec(0,0,-1),4);
        assertEquals(3,profile.distance(ray,4,3,0,0,0,0,1),.002);
        assertEquals(2,profile.distance(ray,4,3,0,-45,35,24,1),.002);
        assertEquals(1,profile.distance(ray,4,3,0,45,-35,48,1),.002);
        assertEquals(1,profile.distance(ray,4,3,0,0,0,100,1),.002);
        assertArrayEquals(new double[]{-1,0,0,-1,0,2,-1,4,0},last.xyz());
        assertThrows(IOException.class,()->samples.add(50,triangle(),2,4,0));
    }

    @Test void refusesMissingRepeatedOrIncompleteSamples() throws IOException {
        var samples=new TransitionGeometry();
        assertThrows(IOException.class,()->samples.add(2,triangle(),2,4,0));
        samples.add(1,triangle(),2,4,0);
        assertThrows(IOException.class,()->samples.add(1,triangle(),2,4,0));
        assertThrows(IOException.class,()->samples.add(3,triangle(),2,4,0));
        assertThrows(IOException.class,samples::encode);
    }

    @Test void rejectsInvalidDimensionsAndChangedTopology() throws IOException {
        var samples=new TransitionGeometry();
        assertThrows(IOException.class,()->samples.add(1,triangle(),0,4,0));
        assertThrows(IOException.class,()->samples.add(1,triangle(),2,Double.POSITIVE_INFINITY,0));
        assertThrows(IOException.class,()->samples.add(1,triangle(),2,4,Double.NaN));
        assertThrows(IOException.class,()->samples.add(1,new Surface(new double[9],new int[]{0,1,3}),2,4,0));
        var oversized=new Surface(new double[9],new int[3*(PoseProfile.MAX_FACES+1)]);
        assertThrows(IOException.class,()->samples.add(1,oversized,2,4,0));
        samples.add(1,triangle(),2,4,0);
        assertThrows(IOException.class,()->samples.add(2,triangle(),1,4,0));
        assertThrows(IOException.class,()->samples.add(2,triangle(),2,2,0));
        var swapped=new Surface(triangle().xyz(),new int[]{0,2,1});
        assertThrows(IOException.class,()->samples.add(2,swapped,2,4,0));
    }

    @Test void outOfBoundsSampleCannotProduceAProfile() {
        assertThrows(IOException.class,()->{
            var samples=new TransitionGeometry();
            for(int i=1;i<=49;i++){
                var face=triangle();
                if(i==32)face.xyz()[0]=17;
                samples.add(i,face,2,4,0);
            }
            samples.encode();
        });
    }
}
