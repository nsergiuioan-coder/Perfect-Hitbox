package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VariantGeometryTest {
    @Test void differentSizeAndFacingUseTheSameShape() throws Exception {
        // At +90 degrees, local positive X maps to positive world Z.
        var mesh=new Surface(new double[]{0,0,1, 0,0,2, 0,4,1},new int[]{0,1,2});
        double[] before=mesh.xyz().clone();
        var profile=PoseProfile.read(VariantGeometry.encode(mesh,2,4,90));
        assertArrayEquals(before,mesh.xyz());
        assertFalse(profile.moving());
        for(double width:new double[]{.25,1,2,3}){
            double height=3.5*width;
            var direction=new Vec(0,0,-1);
            var hit=new Ray(new Vec(.6*width,.2*height,5),direction,12);
            var miss=new Ray(new Vec(.9*width,.6*height,5),direction,12);
            assertEquals(5,profile.distance(hit,width,height,0,0,0),.002);
            assertTrue(Double.isInfinite(profile.distance(miss,width,height,0,0,0)));
        }
    }
    @Test void rejectBadDimensions() {
        var mesh=new Surface(new double[9],new int[]{0,1,2});
        assertThrows(java.io.IOException.class,()->VariantGeometry.encode(mesh,0,1,0));
        assertThrows(java.io.IOException.class,()->VariantGeometry.encode(mesh,1,1,Double.NaN));
    }
}
