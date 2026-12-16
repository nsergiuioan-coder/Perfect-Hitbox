package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.io.*;

class VolumesTest {
    private static final float[] BOXES={-2,0,-1,-1,1,1, 1,0,-1,2,1,1};
    private static Ray ray(double x,double y,double z,double distance) {
        return new Ray(new Vec(x,y,z),new Vec(0,0,1),distance);
    }
    @Test void gapAndExtension() {
        assertEquals(Double.POSITIVE_INFINITY,Volumes.first(BOXES,ray(0,.5,-5,16),1,1,0));
        assertEquals(4,Volumes.first(BOXES,ray(1.5,.5,-5,4),1,1,0));
        assertEquals(Double.POSITIVE_INFINITY,Volumes.first(BOXES,ray(1.5,.5,-5,3.999),1,1,0));
        assertEquals(0,Volumes.first(BOXES,ray(-1.5,.5,0,16),1,1,0));
    }
    @Test void rotatedAndScaled() {
        assertEquals(3,Volumes.first(BOXES,ray(0,.8,-5,16),1,1,90),1e-8);
        assertEquals(3,Volumes.first(BOXES,ray(3,1.8,-5,16),2,2,0));
        assertEquals(Double.POSITIVE_INFINITY,Volumes.first(BOXES,ray(3,2.1,-5,16),2,2,0));
        assertEquals(Double.POSITIVE_INFINITY,Volumes.first(BOXES,ray(0,.5,-5,16),0,1,0));
    }
    @Test void corruptProfiles() {
        assertThrows(IOException.class,()->Volumes.load(new ByteArrayInputStream(new byte[8])));
    }
    @Test void exportedSurfacesKeepGapsAndDoNotOverrideDefaults() throws IOException {
        var mesh=new Surface(new double[]{-2,0,0,-1,0,0,-1,1,0,1,0,0,2,0,0,2,1,0},new int[]{0,1,2,3,4,5});
        float[] cells=CollisionBake.cells(mesh,1,1);
        float[][] poses={cells,cells,cells};
        var bytes=new ByteArrayOutputStream();
        Volumes.write(bytes,java.util.Map.of("mod:one",poses));
        Volumes result=Volumes.load(new ByteArrayInputStream(bytes.toByteArray()));
        bytes.reset();
        float[][] other={BOXES,BOXES,BOXES};
        Volumes.write(bytes,java.util.Map.of("mod:one",other,"mod:two",other));
        result.includeMissing(Volumes.load(new ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(2,result.size());
        assertEquals(5,result.distance("mod:one",ray(-1.25,.25,-5,12),1,1,0,0),.1);
        assertEquals(4,result.distance("mod:two",ray(-1.25,.25,-5,12),1,1,0,0));
        assertFalse(Double.isFinite(result.distance("mod:one",ray(0,.25,-5,12),1,1,0,0)));
        assertThrows(IllegalArgumentException.class,()->CollisionBake.cells(mesh,0,1));
    }
}
