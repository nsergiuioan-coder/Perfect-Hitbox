package perfecthitbox;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.DeflaterOutputStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LocalYawTest {
    // Triangle around a moving pivot, followed by one attached to the body.
    private static final short[] BASE={1200,0,100, 800,250,-200, 300,100,400, 200,0,0, 0,200,0, 0,0,100};
    private static short[] probe(int sign){
        short[] frame=BASE.clone();
        for(int p=0;p<frame.length;p+=3){
            int qx=p<9?BASE[p]-500:0,qz=p<9?BASE[p+2]+50:0;
            frame[p]=(short)(qx-sign*(BASE[p+2]-qz));
            frame[p+2]=(short)(qz+sign*(BASE[p]-qx));
        }
        return frame;
    }
    private static LocalYaw correction(){
        return LocalYaw.infer(BASE,probe(1),probe(-1));
    }
    private static int size(byte[] wire){
        return Short.toUnsignedInt(ByteBuffer.wrap(wire).getShort(4));
    }
    @Test void tracksFixedHeadingAroundTurningPivot()throws IOException{
        var inferred=correction();
        assertNotNull(inferred);
        byte[] wire=inferred.wrap(new byte[]{1,2,3});
        assertEquals(6+size(wire)+3,wire.length);
        var yaw=LocalYaw.read(wire,size(wire),2);
        assertEquals(12,yaw.cost());
        for(int angle:new int[]{0,17,-90,90,-140,180}){
            double s=Math.sin(Math.toRadians(angle)),c=Math.cos(Math.toRadians(angle));
            double[] v=new double[BASE.length];
            for(int j=0;j<v.length;j++)v[j]=BASE[j]/4095.;
            yaw.apply(v,c,s);
            for(int p=0;p<9;p+=3){
                assertEquals((500*c+50*s+BASE[p]-500)/4095.,c*v[p]-s*v[p+2],1e-10);
                assertEquals((500*s-50*c+BASE[p+2]+50)/4095.,s*v[p]+c*v[p+2],1e-10);
                assertEquals(BASE[p+1]/4095.,v[p+1]);
            }
            for(int j=9;j<v.length;j++)assertEquals(BASE[j]/4095.,v[j]);
        }
    }
    @Test void skipsRigidAndUnreliableSamples(){
        var plus=probe(1);
        plus[0]+=100;
        assertNull(LocalYaw.infer(BASE,plus,probe(-1)));
        assertNull(LocalYaw.infer(BASE,probe(-1),probe(1)));
        assertNull(LocalYaw.infer(BASE,new short[9],probe(-1)));
        assertNull(LocalYaw.infer(new short[9],new short[9],new short[9]));
        var large=new byte[PoseProfile.MAX_BYTES];
        assertSame(large,assertDoesNotThrow(()->correction().wrap(large)));
    }
    @Test void rejectsBadLengthsAndCorruption()throws IOException{
        var wire=correction().wrap(new byte[]{1,2});
        int n=size(wire);
        assertThrows(IOException.class,()->LocalYaw.read(wire,n,1));
        assertThrows(IOException.class,()->LocalYaw.read(wire,n,3));
        assertThrows(IOException.class,()->LocalYaw.read(wire,n+1,2));
        ByteBuffer.wrap(wire).putShort(4,(short)(n+1));
        assertThrows(IOException.class,()->LocalYaw.read(wire,n+1,2));
        ByteBuffer.wrap(wire).putShort(4,(short)n);
        wire[7]^=42;
        assertThrows(IOException.class,()->LocalYaw.read(wire,n,2));
    }
    @Test void rejectsOversizeOffsetsAndEmptyData()throws IOException{
        for(int x:new int[]{0,3072,-32768}){
            var raw=ByteBuffer.allocate(12).putShort((short)x).putShort((short)x).array();
            var packed=new ByteArrayOutputStream();
            try(var out=new DeflaterOutputStream(packed)){out.write(raw);}
            var wire=ByteBuffer.allocate(packed.size()+7).putInt(LocalYaw.MAGIC)
                .putShort((short)packed.size()).put(packed.toByteArray()).put((byte)1).array();
            assertThrows(IOException.class,()->LocalYaw.read(wire,size(wire),1));
        }
    }
}
