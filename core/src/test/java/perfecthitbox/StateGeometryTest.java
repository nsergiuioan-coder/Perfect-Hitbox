package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class StateGeometryTest {
    private static StateGeometry sample(double width,double height,double offset){
        return new StateGeometry(new Surface(new double[]{0,0,0,width,0,0,0,height+offset,0},
            new int[]{0,1,2}),width,height);
    }
    private final StateGeometry normal=sample(1,1,0);
    @Test void dimensionsAlreadyAccountForScale(){
        var scaled=sample(2,3,0);
        assertEquals(0,normal.response(normal,scaled,scaled));
    }
    @Test void requiresRepeatableShapeChange(){
        var altered=sample(2,3,1);
        assertTrue(normal.response(normal,altered,altered)>0);
        assertEquals(0,normal.response(normal,altered,normal));
        assertEquals(0,normal.response(altered,altered,altered));
        var noise=sample(1,1,.0001);
        assertEquals(0,normal.response(normal,noise,noise));
    }
    @Test void differentTopologyMustAlsoRepeat(){
        var doubled=new StateGeometry(new Surface(normal.mesh().xyz(),new int[]{0,1,2,2,1,0}),1,1);
        assertTrue(normal.response(normal,doubled,doubled)>0);
        assertEquals(0,normal.response(normal,doubled,normal));
    }
    @Test void preferPhysicalChangeToLargerVisualGesture(){
        var gesture=sample(1,1,1);
        var resized=sample(2,2,.1);
        assertTrue(normal.response(normal,resized,resized)>normal.response(normal,gesture,gesture));
    }
    @Test void invalidDimensionsOrCornersFailClosed(){
        assertThrows(IllegalArgumentException.class,()->sample(1,0,0));
        assertThrows(IllegalArgumentException.class,()->normal.distance(sample(1,1,Double.NaN)));
    }
}
