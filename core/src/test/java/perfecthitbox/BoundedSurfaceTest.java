package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;

class BoundedSurfaceTest {
    private static Surface triangle(double x,double far) {
        return new Surface(new double[]{x,0,0, far,0,0, x,1,0},new int[]{0,1,2});
    }
    private static boolean hit(Surface mesh,double x,double y){
        return Direct.first(new Ray(new Vec(x,y,2),new Vec(0,0,-1),4),mesh,4).isPresent();
    }
    @Test void cutPreservesInteriorAndDoesNotInventACap() throws Exception {
        var before=triangle(0,20);
        assertThrows(MotionCurves.OutsideBounds.class,()->MotionCurves.quantize(before,1,1));
        var after=BoundedSurface.clip(before,1,1);
        assertEquals(2,after.faceCount());
        assertDoesNotThrow(()->MotionCurves.quantize(after,1,1));
        for(double x=-1.333;x<8;x+=.241)for(double y=.033;y<1.1;y+=.085)
            assertEquals(hit(before,x,y),hit(after,x,y));
        assertTrue(hit(before,9,.2));
        assertFalse(hit(after,9,.2));
        assertFalse(hit(after,7,.8));
        assertFalse(Direct.first(new Ray(new Vec(9,.3,.1),new Vec(-1,0,0),4),after,4).isPresent());
    }
    @Test void clipsAllAxesAndRejectsAnEmptyOrInvalidMesh()throws Exception {
        assertThrows(IOException.class,()->BoundedSurface.clip(triangle(9,11),1,1));
        assertThrows(IOException.class,()->BoundedSurface.clip(triangle(0,Double.NaN),1,1));
        assertThrows(IOException.class,()->BoundedSurface.clip(triangle(0,2),0,1));
        var source=new Surface(new double[]{-30,-2,2, 30,2,2, 0,0,-30},new int[]{0,1,2});
        var result=BoundedSurface.clip(source,.5,.1);
        assertDoesNotThrow(()->MotionCurves.quantize(result,.5,.1));
        for(int p:result.indices())for(int k=0;k<3;k++)
            assertTrue(Math.abs(result.xyz()[3*p+k])<=(k==1?.8:4));
    }
}
