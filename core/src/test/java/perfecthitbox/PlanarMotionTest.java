package perfecthitbox;

import java.io.*;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanarMotionTest {
    private static short[][][] motion(int faces){
        var frames=new short[9][49][faces*9];
        var random=new Random(98765);
        for(int i=0;i<9;i++)for(int j=0;j<faces*9;j++){
            int base=random.nextInt(8191)-4095;
            boolean shared=i>0 && random.nextInt(10)<9;
            for(int t=0;t<49;t++){
                base+=random.nextInt(7)-3;
                frames[i][t][j]=shared?frames[i-1][t][j]:(short)base;
            }
        }
        // Opposite signs at the two limits exercise 16-bit delta wrapping.
        frames[0][0][0]=32760;
        frames[0][1][0]=-32760;
        return frames;
    }

    private static byte[] unpack(byte[] encoded)throws IOException{
        try(var in=new InflaterInputStream(new ByteArrayInputStream(encoded))){return in.readAllBytes();}
    }
    private static byte[] deflate(byte[] data)throws IOException{
        var bytes=new ByteArrayOutputStream();
        try(var out=new DeflaterOutputStream(bytes)){out.write(data);}
        return bytes.toByteArray();
    }
    private static void roundTrip(int faces,int precision)throws IOException{
        var frames=motion(faces);
        byte[] wire=MotionCurves.encode(frames,true,12,0);
        assertTrue(wire.length<=PoseProfile.MAX_BYTES);
        var raw=unpack(wire);
        assertEquals('6',raw[3]);
        assertEquals(precision,raw[15]);
        var profile=PoseProfile.read(wire);
        assertEquals(faces,profile.faces());
        var curves=profile.transitionCurves();
        assertNotNull(curves);
        assertEquals(1,curves.step);
        for(int i=0;i<9;i++)for(int t=0;t<49;t++)for(int j=0;j<faces*9;j++){
            int value=frames[i][t][j];
            if(precision==5 && t!=0)value=(value+1)&~1;
            assertEquals(value,curves.paths[t][curves.slots[i][j]]);
        }
    }

    @Test void transposesTimeAndAngleDeltasWithoutPrecisionLoss()throws IOException{
        roundTrip(66,4);
    }
    @Test void preservesFullPrecisionFirstFrameWhenQuantizingLaterDeltas()throws IOException{
        roundTrip(78,5);
    }
    @Test void rejectsInvalidPlanarHeadersAndSlots()throws IOException{
        byte[] raw=unpack(MotionCurves.encode(motion(66),true,12,0));
        assertEquals(4,raw[15]);
        byte[] truncated=Arrays.copyOf(raw,raw.length-1);
        assertThrows(IOException.class,()->PoseProfile.read(deflate(truncated)));
        byte[] staticMode=raw.clone();
        staticMode[8]=0;
        assertThrows(IOException.class,()->PoseProfile.read(deflate(staticMode)));
        byte[] invalidAnchor=raw.clone();
        invalidAnchor[15]=5;
        assertThrows(IOException.class,()->PoseProfile.read(deflate(invalidAnchor)));
        // Set the first slot delta to -1, invalid for the first angle.
        int slotStart=raw.length-66*9*9*2;
        raw[slotStart]=0;
        raw[slotStart+66*9*9]=1;
        assertThrows(IOException.class,()->PoseProfile.read(deflate(raw)));
    }
}
