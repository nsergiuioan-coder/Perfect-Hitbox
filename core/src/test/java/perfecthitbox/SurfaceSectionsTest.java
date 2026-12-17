package perfecthitbox;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceSectionsTest {
    @Test void planeThroughAQuadProducesNoDiagonal(){
        int[] lines={0};
        assertTrue(SurfaceSections.trace(new float[]{0,0,0,1,0,0,1,1,0,0,1,0},4,.25f,(x,y,z,u,v,w)->{
            assertEquals(0,z);assertEquals(0,w);
            assertTrue(x==u || y==v);
            assertEquals(1,Math.abs(x-u)+Math.abs(y-v),1e-6);
            lines[0]++;return true;
        }));
        assertEquals(8,lines[0]);
    }
    @Test void triangleIsClippedAtItsSlope(){
        int[] lines={0};
        assertTrue(SurfaceSections.trace(new float[]{0,0,0,1,0,0,0,1,0},3,.5f,(x,y,z,u,v,w)->{
            assertEquals(1,Math.max(x+y,u+v),1e-6);lines[0]++;return true;
        }));
        assertEquals(4,lines[0]);
    }
    @Test void rejectsBadGeometryAndHonorsBudget(){
        SurfaceSections.Segment no=(x,y,z,u,v,w)->false;
        float[] p={0,0,0,1,0,0,0,1,0};
        assertFalse(SurfaceSections.trace(p,3,.1f,no));
        assertFalse(SurfaceSections.trace(p,3,0,no));
        assertFalse(SurfaceSections.trace(p,3,1e-9f,no));
        p[7]=Float.NaN;
        assertFalse(SurfaceSections.trace(p,3,1,no));
    }
}
