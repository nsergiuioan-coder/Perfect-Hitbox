package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import java.util.zip.*;
import java.io.*;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class CompactProfileTest {
    private static short[][][] frames(){
        var values=new short[9][MotionCurves.TICKS][9];
        for(int i=0;i<9;i++)for(int t=0;t<MotionCurves.TICKS;t++){
            int side=(i%3-1)*300;
            values[i][t]=new short[]{(short)(side+t*96),0,0,(short)(side+800+t*96),0,0,
                                    (short)(side+t*96),800,0};
        }
        return values;
    }
    private static byte[][] schedule(){
        byte[][] map=new byte[13][];
        for(int gap=2;gap<=12;gap++){
            map[gap]=new byte[(MotionCurves.TICKS-1)/gap];
            Arrays.fill(map[gap],(byte)20);
        }
        return map;
    }
    private static byte[] unzip(byte[] data)throws IOException {
        return new InflaterInputStream(new ByteArrayInputStream(data)).readAllBytes();
    }
    private static byte[] zip(byte[] raw)throws IOException {
        var b=new ByteArrayOutputStream();
        try(var stream=new DeflaterOutputStream(b)){stream.write(raw);}
        return b.toByteArray();
    }
    @Test void sparseAndAgeClocksAreIndependent() throws Exception {
        var profile=PoseProfile.read(MotionCurves.encode(frames(),true,12,0,false,false,schedule()));
        assertFalse(profile.followsAge());
        var ray=new Ray(new Vec(.5,.02,1),new Vec(0,0,-1),2);
        assertEquals(1.,profile.distance(ray,1,1,0,0,0,5,5),.0001);
        assertFalse(Double.isFinite(profile.distance(ray,1,1,0,0,0,5,1)));
        assertFalse(Double.isFinite(profile.distance(ray,1,1,0,0,0,6,5)));
        var age=PoseProfile.read(MotionCurves.encode(frames(),true,1,0,false,true,null));
        assertTrue(age.followsAge());
        assertFalse(Double.isFinite(age.distance(ray,1,1,0,0,0,5,1)));
        assertEquals(1.,age.distance(ray,1,1,0,0,0,20,1),.0001);
    }
    @Test void malformedEncodingIsRejected() throws Exception {
        var bytes=unzip(MotionCurves.encode(frames(),true,1,0,false,false,schedule()));
        assertEquals(5,bytes[3]-'0');
        for(int pos:new int[]{13,14,15}){
            byte[] copy=bytes.clone();
            copy[pos]=(byte)255;
            assertThrows(IOException.class,()->PoseProfile.read(zip(copy)));
        }
        byte[] copy=bytes.clone();
        copy[copy.length-2]=(byte)128;
        copy[copy.length-1]=0;
        assertThrows(IOException.class,()->PoseProfile.read(zip(copy)));
        assertThrows(IOException.class,()->PoseProfile.read(zip(Arrays.copyOf(bytes,bytes.length-1))));
        var plain=unzip(MotionCurves.encode(frames(),true,1,0));
        plain[13]=3;plain[15]=0x20;plain[16]=0;
        assertThrows(IOException.class,()->PoseProfile.read(zip(plain)));
    }
    @Test void legacyStaticProfileRemainsReadable() throws IOException {
        var bytes=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(bytes)){
            out.writeInt(0x50485034);out.writeBoolean(true);out.writeBoolean(false);
            out.writeShort(1);out.writeByte(0);out.writeByte(0);out.writeByte(0);out.writeShort(2);
            out.writeShort(0);out.writeShort(4095);
            for(int i=0;i<9;i++)for(int x:new int[]{0,0,0,1,0,0,0,1,0})out.writeShort(x);
        }
        var p=PoseProfile.read(zip(bytes.toByteArray()));
        assertFalse(p.moving());
        assertEquals(1,p.faces());
        assertEquals(1.,p.distance(new Ray(new Vec(.2,.2,1),new Vec(0,0,-1),3),1,1,0,0,0),.0001);
    }
}
