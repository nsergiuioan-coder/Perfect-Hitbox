package perfecthitbox;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.DeflaterOutputStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BodyRotationTest {
    // Depth in body space after undoing the renderer's yaw. The fourth
    // harmonic is the highest frequency resolved by nine samples per turn.
    private static double depth(double yaw,double pitch) {
        double a=Math.toRadians(yaw),p=Math.toRadians(pitch);
        return .25+.12*Math.cos(2*a)-.08*Math.sin(2*a)
            +.1*Math.sin(4*a)+(.06+.15*Math.sin(p))*Math.cos(4*a);
    }

    private static byte[] encode() throws IOException {
        short[][] frames=new short[BodyRotation.COUNT][];
        for(int p=0;p<3;p++)for(int y=0;y<9;y++){
            double z=depth(y*40,(p-1)*35);
            var triangle=new Surface(new double[]{0,0,z, .8,0,z, 0,1,z},new int[]{0,1,2});
            frames[p*9+y]=MotionCurves.quantize(triangle,1,1);
        }
        byte[] wire=BodyRotation.encode(frames);
        assertNotNull(wire);
        assertTrue(wire.length<=PoseProfile.MAX_BYTES);
        return wire;
    }

    private static void checkDepth(PoseProfile profile,double yaw,double pitch) {
        // Rotate a ray at local (.2,.25) into world space for width 2, height 3.
        double a=Math.toRadians(yaw),c=Math.cos(a),s=Math.sin(a);
        var ray=new Ray(new Vec(.4*c-3*s,.75,.4*s+3*c),new Vec(s,0,-c),5);
        assertEquals(3-2*depth(yaw,pitch),profile.distance(ray,2,3,yaw,0,pitch),.001,
            "body yaw "+yaw+", pitch "+pitch);
    }

    @Test void interpolatesSecondAndFourthHarmonicsAcrossTheSeam() throws IOException {
        var profile=PoseProfile.read(encode());
        assertEquals(1,profile.faces());
        assertFalse(profile.moving());
        for(double pitch:new double[]{-35,-14,0,23,35})
            for(double yaw:new double[]{-380,-1,0,15,40,78.5,145,250,320,340,359,360,375})
                checkDepth(profile,yaw,pitch);
    }

    @Test void cachedPoseTracksBodyTurnsAtFixedHeadPitchAndTime() throws IOException {
        var profile=PoseProfile.read(encode());
        for(double yaw:new double[]{0,0,90,90,22.5,0})
            checkDepth(profile,yaw,0);
    }

    @Test void rejectsDamagedOrTruncatedWire() throws IOException {
        byte[] wire=encode();
        assertThrows(IOException.class,()->PoseProfile.read(Arrays.copyOf(wire,wire.length/2)));
        wire[0]^=(byte)0xff;
        assertThrows(IOException.class,()->PoseProfile.read(wire));
    }

    private static byte[] singleTrack(int shift,int slot,int start,boolean extra) throws IOException {
        var buffer=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(new DeflaterOutputStream(buffer))){
            out.writeInt(BodyRotation.FORMAT);
            out.writeShort(1);
            out.writeShort(1);
            out.writeByte(shift);
            for(int i=0;i<9;i++)out.writeShort(i==8?slot:0);
            for(int i=0;i<BodyRotation.COUNT;i++)out.writeShort(i==0?start:0);
            if(extra)out.writeByte(1);
        }
        return buffer.toByteArray();
    }

    @Test void validatesTracksInsideWellFormedCompressedStreams() throws IOException {
        assertEquals(1,PoseProfile.read(singleTrack(3,0,4095,false)).faces());
        assertThrows(IOException.class,()->PoseProfile.read(singleTrack(4,0,0,false)));
        assertThrows(IOException.class,()->PoseProfile.read(singleTrack(0,1,0,false)));
        assertThrows(IOException.class,()->PoseProfile.read(singleTrack(3,0,4096,false)));
        assertThrows(IOException.class,()->PoseProfile.read(singleTrack(0,0,0,true)));
    }

    @Test void incompressibleFramesExceedTheWireBudget() throws IOException {
        // Stay below the track count limit so the compressed byte limit is tested.
        var frames=new short[BodyRotation.COUNT][128*9];
        var random=new Random(729);
        for(short[] frame:frames)for(int i=0;i<frame.length;i++)
            frame[i]=(short)(random.nextInt(8191)-4095);
        assertNull(BodyRotation.encode(frames));
    }
}
