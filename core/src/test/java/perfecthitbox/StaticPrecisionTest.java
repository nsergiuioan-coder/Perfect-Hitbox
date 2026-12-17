package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Arrays;
import java.io.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;

class StaticPrecisionTest {
    private static byte[] encode()throws IOException {
        var mesh=new Surface(new double[]{0,0,0,1,0,0,0,1.000037,0},new int[]{0,1,2});
        var frames=new int[9][];
        Arrays.fill(frames,MotionCurves.fixed(mesh,1,1));
        return MotionCurves.fixedStatic(frames,true);
    }
    @Test void preservesEdgesOnEitherSideOfTheOldGrid()throws IOException {
        var p=PoseProfile.read(encode());
        assertFalse(p.moving());
        assertEquals(1,p.faces());
        var dir=new Vec(0,0,-1);
        assertEquals(1,p.distance(new Ray(new Vec(.000001,1.000034,1),dir,3),1,1,0,0,0),1e-8);
        assertTrue(Double.isInfinite(p.distance(new Ray(new Vec(.000001,1.000039,1),dir,3),1,1,0,0,0)));
    }
    @Test void rejectsInvalidDictionariesAndTimelines()throws IOException{
        var data=new InflaterInputStream(new ByteArrayInputStream(encode())).readAllBytes();
        for(int pos:new int[]{8,13,14,15,16}){
            byte[] copy=data.clone();
            copy[pos]=(byte)127;
            var bytes=new ByteArrayOutputStream();
            try(var out=new DeflaterOutputStream(bytes)){out.write(copy);}
            assertThrows(IOException.class,()->PoseProfile.read(bytes.toByteArray()));
        }
        var invalid=new int[9][9];
        invalid[4][7]=Integer.MIN_VALUE;
        assertThrows(IOException.class,()->MotionCurves.fixedStatic(invalid,true));
    }
}
