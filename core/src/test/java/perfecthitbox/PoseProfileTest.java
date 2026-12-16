package perfecthitbox;

import java.io.IOException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PoseProfileTest {
    @Test void delayedCaptureDistinguishesAgeFromRelativeTime() throws IOException {
        short[][][] frames=new short[9][MotionCurves.TICKS][9];
        for(var angle:frames)for(int t=0;t<angle.length;t++){
            angle[t][0]=(short)(t+1);
            angle[t][3]=4095;
            angle[t][7]=4095;
        }
        assertTrue(PoseProfile.read(MotionCurves.encode(frames,true,12,0)).followsAge());
        assertFalse(PoseProfile.read(MotionCurves.encode(frames,true,5,0)).followsAge());
        assertFalse(PoseProfile.read(MotionCurves.encode(frames,true,12,8)).followsAge());
        assertFalse(PoseProfile.read(MotionCurves.encode(frames,true,12,0,true)).followsAge());
    }
    private static byte[] encode() throws IOException {
        var frames=new Surface[9];
        for(int i=0;i<9;i++) {
            double x=Math.sin(Math.toRadians(PoseProfile.yaw(i)));
            double y=Math.sin(Math.toRadians(PoseProfile.pitch(i)));
            frames[i]=new Surface(new double[]{x-.1,y,0,x+.1,y,0,x,y+.2,0},new int[]{0,1,2});
        }
        return PoseProfile.encode(frames,1,1);
    }
    @Test void continuousYawPitchAndScaling() throws Exception {
        var p=PoseProfile.read(encode());
        Ray ray=new Ray(new Vec(1,1.2,6),new Vec(0,0,-1),8);
        assertEquals(6,p.distance(ray,2,2,0,30,30),1e-4);
        assertFalse(Double.isFinite(p.distance(ray,2,2,0,-30,30)));
        assertFalse(Double.isFinite(p.distance(ray,2,2,0,30,Double.NaN)));
        assertEquals(6,p.distance(new Ray(new Vec(-6,1.2,1),new Vec(1,0,0),8),2,2,90,30,30),1e-4);
        assertFalse(Double.isFinite(p.distance(new Ray(ray.origin(),ray.unitDirection(),5.9),2,2,0,30,30)));
    }
    @Test void malformed() throws Exception {
        byte[] raw=encode();
        assertThrows(IOException.class,()->PoseProfile.read(Arrays.copyOf(raw,raw.length-4)));
        assertThrows(IOException.class,()->PoseProfile.read(new byte[30001]));
        assertThrows(IOException.class,()->PoseProfile.read(new byte[8]));
    }
    @Test void animationFollowsServerAgeAndLoops() throws Exception {
        short[][][] frames=new short[9][MotionCurves.TICKS][];
        for(int i=0;i<9;i++)for(int t=0;t<MotionCurves.TICKS;t++) {
            double x=t==0 ? 0 : (t-1)%8*.25;
            frames[i][t]=MotionCurves.quantize(new Surface(
                new double[]{x-.05,0,0,x+.05,0,0,x,.2,0},new int[]{0,1,2}),1,1);
        }
        var profile=PoseProfile.read(MotionCurves.encode(frames,true,1,8));
        var ray=new Ray(new Vec(.5,.05,2),new Vec(0,0,-1),4);
        assertTrue(profile.moving());
        assertFalse(Double.isFinite(profile.distance(ray,1,1,0,0,0,0,1)));
        assertEquals(2,profile.distance(ray,1,1,0,0,0,3,1),.001);
        assertEquals(2,profile.distance(ray,1,1,0,0,0,11,1),.001);
        assertFalse(Double.isFinite(profile.distance(ray,1,1,0,0,0,12,1)));
    }
}
