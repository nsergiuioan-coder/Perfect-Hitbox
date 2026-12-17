package perfecthitbox;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PoseBundleTest {
    private static byte[] plain() throws IOException {
        var frames=new Surface[PoseProfile.FRAMES];
        Arrays.fill(frames,new Surface(new double[]{0,0,0, 1,0,0, 0,1,0},new int[]{0,1,2}));
        return PoseProfile.encode(frames,1,1);
    }

    private static byte[] animated() throws IOException {
        short[][][] frames=new short[PoseProfile.FRAMES][MotionCurves.TICKS][];
        for(var angle:frames)for(int t=0;t<angle.length;t++){
            double z=t/100.;
            var surface=new Surface(new double[]{0,0,z, 1,0,z, 0,1,z, 1,1,z},new int[]{0,1,2, 1,3,2});
            angle[t]=MotionCurves.quantize(surface,1,1);
        }
        return MotionCurves.encode(frames,true,12,0);
    }

    private static byte[] wire(byte[] base,int selector,byte[] alternate){
        return ByteBuffer.allocate(8+base.length+alternate.length).putInt(0x50485831)
            .putShort((short)selector).putShort((short)base.length).put(base).put(alternate).array();
    }

    @Test void plainAndScaledCacheEntriesRemainCompatible() throws IOException {
        for(byte[] bytes:new byte[][]{plain(),PoseProfile.scaled(plain(),31)}){
            assertArrayEquals(bytes,PoseBundle.pack(bytes,PoseBundle.NONE,null));
            var bundle=PoseBundle.read(bytes);
            assertEquals(PoseBundle.NONE,bundle.selector());
            assertNull(bundle.alternate());
            assertSame(bundle.base(),bundle.select(false));
            assertSame(bundle.base(),bundle.select(true));
            assertEquals(PoseProfile.read(bytes).scaleField(),bundle.base().scaleField());
            assertEquals(bundle.base().cost(),bundle.cost());
            assertEquals(1,bundle.faces());
        }
    }

    @Test void selectionPreservesMotionAndChargesBothProfiles() throws IOException {
        byte[] base=plain(),alt=animated();
        for(int selector:new int[]{0,17,254,PoseBundle.BABY}){
            byte[] packed=PoseBundle.pack(base,selector,alt);
            assertArrayEquals(wire(base,selector,alt),packed);
            var bundle=PoseBundle.read(packed);
            assertEquals(selector,bundle.selector());
            assertEquals(3,bundle.faces());
            assertEquals(PoseProfile.read(base).cost()+PoseProfile.read(alt).cost(),bundle.cost());
            assertSame(bundle.base(),bundle.select(false));
            assertSame(bundle.alternate(),bundle.select(true));
            assertTrue(bundle.alternate().moving());
            var ray=new Ray(new Vec(.2,.2,1),new Vec(0,0,-1),2);
            assertEquals(.80,bundle.select(true).distance(ray,1,1,0,0,0,20,1),.001);
            assertEquals(1,bundle.select(false).distance(ray,1,1,0,0,0,20,1),.001);
        }
    }

    @Test void rejectsInvalidSelectorsLengthsAndTruncation() throws IOException {
        byte[] base=plain(),valid=wire(base,0,base);
        for(int selector:new int[]{PoseBundle.NONE,-2,256,65535}){
            assertThrows(IOException.class,()->PoseBundle.pack(base,selector,base));
            assertThrows(IOException.class,()->PoseBundle.read(wire(base,selector,base)));
        }
        assertThrows(IOException.class,()->PoseBundle.pack(base,0,null));
        for(int length:new int[]{0,4,7,8,8+base.length,9+base.length})
            assertThrows(IOException.class,()->PoseBundle.read(Arrays.copyOf(valid,length)));
        for(int length:new int[]{0,base.length*2,30001,65535}){
            var corrupt=ByteBuffer.wrap(valid.clone()).putShort(6,(short)length).array();
            assertThrows(IOException.class,()->PoseBundle.read(corrupt));
        }
        assertThrows(IOException.class,()->PoseBundle.read(new byte[PoseBundle.MAX_BYTES+1]));
    }

    @Test void neitherChildCanBeNestedScaledInvalidOrOversized() throws IOException {
        byte[] base=plain();
        for(byte[] invalid:new byte[][]{wire(base,0,base),PoseProfile.scaled(base,4),
                new byte[8],Arrays.copyOf(base,PoseProfile.MAX_BYTES+1)}){
            assertThrows(IOException.class,()->PoseBundle.pack(invalid,0,base));
            assertThrows(IOException.class,()->PoseBundle.pack(base,0,invalid));
            assertThrows(IOException.class,()->PoseBundle.read(wire(invalid,0,base)));
            assertThrows(IOException.class,()->PoseBundle.read(wire(base,0,invalid)));
        }
        assertThrows(IOException.class,()->PoseBundle.pack(new byte[3],PoseBundle.NONE,null));
    }
}
