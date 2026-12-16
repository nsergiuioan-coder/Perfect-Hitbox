package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class NativeGeometryTest {
    @Test void plainCoreFallsBackToJavaForLargeTargets() {
        assertFalse(NativeGeometry.available());
        var origin = new Vec(1,2,-1);
        int[] indices = new int[3 * 1024];
        for (int i=0; i<indices.length; i++) indices[i] = i%3;
        var mesh = new Surface(new double[]{-1,-1,2, 1,-1,2, 0,1,2}, indices);
        var target = new SurfaceIndex.Target(origin, mesh);
        var ray = new Ray(origin, new Vec(0,0,1), 2);
        assertEquals(new Hit(0,2), target.first(ray, 3).orElseThrow());
        assertTrue(target.first(ray, 2).isEmpty());
        assertEquals(0, NativeGeometry.boundsCalls());
        assertEquals(0, NativeGeometry.nearestCalls());
    }
}
