package perfecthitbox;

import java.io.*;
import java.util.Random;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SharedMotionTest {
    private static byte[] example(int points,int rank,int index,int divisor,int gain)throws IOException {
        var buffer=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(new DeflaterOutputStream(buffer))){
            out.writeInt(SharedMotion.FORMAT);out.writeBoolean(true);out.writeBoolean(false);
            out.writeShort(1);out.writeByte(1);out.writeByte(1);out.writeByte(0);
            out.writeShort(points);out.writeByte(0);out.writeByte(1);out.writeByte(rank);
            out.writeShort(0);out.writeShort(1);out.writeShort(index);
            for(int i=0;i<rank;i++){
                out.writeShort(divisor);
                for(int r=0;r<9*49*3;r++)out.writeShort(r%(49*3)==i?gain:0);
                out.writeShort(0);out.writeShort(divisor);out.writeShort(divisor);
            }
        }
        return buffer.toByteArray();
    }

    @Test void boundedDecoderRejectsMalformedSharedTerms()throws IOException {
        assertTrue(PoseProfile.read(example(3,2,1,4095,4095)).moving());
        assertThrows(IOException.class,()->PoseProfile.read(example(4,2,1,4095,4095)));
        assertThrows(IOException.class,()->PoseProfile.read(example(3,25,1,4095,4095)));
        assertThrows(IOException.class,()->PoseProfile.read(example(3,2,2,4095,4095)));
        assertThrows(IOException.class,()->PoseProfile.read(example(3,2,1,0,4095)));
        assertThrows(IOException.class,()->PoseProfile.read(example(3,2,1,4095,4096)));
        assertThrows(IOException.class,()->PoseProfile.read(example(3,2,1,32767,4095)));
    }

    @Test void denseArticulationKeepsAllTrianglesAndTheAnimationClock()throws IOException {
        int faces=192;
        var frames=new short[9][49][faces*9];
        var random=new Random(1224);
        for(int p=0;p<faces*3;p++){
            double x=random.nextDouble()-.5,y=random.nextDouble(),z=random.nextDouble()-.5;
            for(int i=0;i<9;i++)for(int t=0;t<49;t++){
                double a=(i-4)*.26+t*.052, c=Math.cos(a),s=Math.sin(a);
                frames[i][t][p*3]=(short)Math.round(4095*(x*c-z*s));
                frames[i][t][p*3+1]=(short)Math.round(4095*(y+.1*s));
                frames[i][t][p*3+2]=(short)Math.round(4095*(x*s+z*c));
            }
        }
        byte[] raw=MotionCurves.encode(frames,true,12,0);
        assertTrue(raw.length<=PoseProfile.MAX_BYTES);
        var profile=PoseProfile.read(raw);
        assertTrue(profile.moving() && profile.followsAge());
        assertEquals(faces,profile.faces());
        try(var in=new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(raw)))){
            int magic=in.readInt();
            assertTrue(in.readBoolean());assertFalse(in.readBoolean());
            assertEquals(faces,in.readUnsignedShort());
            var curves=MotionCurves.read(in,faces,magic);
            assertTrue(curves.cost()<=MotionCurves.MAX_CURVES*MotionCurves.TICKS+9*9*faces);
            int worst=0;
            for(int i=0;i<9;i++)for(int j=0;j<faces*9;j++)for(int t=0;t<curves.count;t++){
                int error=frames[i][t*curves.step][j]-curves.paths[t][curves.slots[i][j]];
                worst=Math.max(worst,Math.abs(error));
            }
            assertTrue(worst<=8,"error "+worst);
        }
    }
}
