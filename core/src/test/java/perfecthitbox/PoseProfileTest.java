package perfecthitbox;

import java.io.IOException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PoseProfileTest {
    @Test void broadPhaseKeepsEveryReplayAndLiveBlocker() throws IOException {
        var p=PoseProfile.read(trajectory(2));
        int hits=0,skips=0;
        var random=new java.util.Random(506714);
        for(int i=0;i<10000;i++){
            double yaw=random.nextDouble()*360;
            double width=.1+random.nextDouble()*4, height=.1+random.nextDouble()*6;
            double x=(random.nextDouble()-.5)*18,y=(random.nextDouble()-.5)*12;
            double dx=(random.nextDouble()-.5)*1.6,dy=(random.nextDouble()-.5)*1.6;
            double dz=(random.nextDouble()-.5)*.8;
            var d=new Vec(0,0,-1);
            var shot=new Ray(new Vec(x,y,5),d,10);
            boolean skip=p.outsideReplay(shot,0,0,0,width,height);
            if(skip)skips++;
            for(int j=0;j<2;j++){
                var test=new Ray(new Vec(x-j*dx,y-j*dy,5-j*dz),d,10);
                if(p.distance(test,width,height,yaw,0,0)<=10){
                    assertFalse(skip);
                    hits++;
                }
            }
        }
        assertTrue(hits>20);
        assertTrue(skips>1000);
    }
    @Test void broadPhaseRetainsEndpointAndRejectsOnlyFiniteSeparation() throws IOException {
        var p=PoseProfile.read(trajectory(2));
        var shot=new Ray(new Vec(30000000,0,0),new Vec(-1,0,0),20);
        assertFalse(p.outsideReplay(shot,29999978.75,0,0,.01,.01));
        assertFalse(p.outsideReplay(shot,30000001.25,0,0,.01,.01));
        assertTrue(p.outsideReplay(shot,29999970,0,0,.01,.01));
        assertFalse(p.outsideReplay(shot,29999970,0,0,Double.NaN,.01));
        assertFalse(p.outsideReplay(shot,Double.NaN,0,0,1,1));
        assertFalse(p.outsideReplay(new Ray(shot.origin(),new Vec(0,0,0),20),0,0,0,1,1));
    }

    @Test void idClockWrapsInterpolatesAndKeysTheCache() throws IOException {
        var data=PoseProfile.withIdMotion(trajectory(2),new IdMotion(48.5,2));
        var p=PoseProfile.read(data);
        var ray=new Ray(new Vec(.2,.2,1),new Vec(0,0,-1),2);
        assertEquals(1-1025./4095,p.distance(ray,1,1,0,0,0,0,1,0),1e-8);
        assertEquals(1-1028./4095,p.distance(ray,1,1,0,0,0,0,1,2),1e-8);
        assertEquals(1-1025./4095,p.distance(ray,1,1,0,0,0,97,1,0),1e-8);
        var wrap=PoseProfile.read(PoseProfile.withIdMotion(trajectory(2),new IdMotion(48.75,1)));
        assertEquals(1-(1072*2+1025)/(3.*4095),wrap.distance(ray,1,1,0,0,0,97,1,0),1e-8);
        assertThrows(IOException.class,()->PoseProfile.scaled(data,7));
        assertThrows(IOException.class,()->PoseProfile.withIdMotion(data,new IdMotion(18,1)));
        data[12]=0;
        assertThrows(IOException.class,()->PoseProfile.read(data));
    }
    @Test void scaleIndexRoundTripAndValidation() throws IOException {
        var plain=trajectory(2);
        assertEquals(-1,PoseProfile.read(plain).scaleField());
        var data=PoseProfile.scaled(plain,254);
        var profile=PoseProfile.read(data);
        assertEquals(254,profile.scaleField());
        var ray=new Ray(new Vec(.2,.2,1),new Vec(0,0,-1),2);
        assertEquals(1-2*1025./4095,profile.distance(ray,2,2,0,0,0),1e-8);
        assertThrows(IOException.class,()->PoseProfile.scaled(data,7));
        assertThrows(IOException.class,()->PoseProfile.scaled(plain,255));
        assertThrows(IOException.class,()->PoseProfile.scaled(plain,-1));
        data[4]=(byte)255;
        assertThrows(IOException.class,()->PoseProfile.read(data));
    }
    private static byte[] trajectory(int precision) throws IOException {
        var buffer=new java.io.ByteArrayOutputStream();
        try(var out=new java.io.DataOutputStream(new java.util.zip.DeflaterOutputStream(buffer))){
            out.writeInt(0x50485036);
            out.writeBoolean(true);out.writeBoolean(false);
            out.writeShort(1);
            out.writeByte(4);out.writeByte(1);out.writeByte(0);
            out.writeShort(3);
            out.writeByte(2);out.writeByte(1);out.writeByte(precision);
            for(int start:new int[]{0,4096,1025}){
                out.writeShort(start);
                for(int i=1;i<=12;i++)out.writeShort(start==1025?1:0);
            }
            for(int i=0;i<9;i++)for(int id:new int[]{0,0,2,1,0,2,0,1,2})out.writeShort(i==0?id:0);
        }
        return buffer.toByteArray();
    }

    @Test void firstSampleRetainsLowBitsAndLaterDeltasUseRoundedBase() throws IOException {
        var p=PoseProfile.read(trajectory(2));
        var ray=new Ray(new Vec(.2,.2,1),new Vec(0,0,-1),2);
        assertEquals(1-1025./4095,p.distance(ray,1,1,0,0,0,0,1),1e-8);
        assertEquals(1-1028./4095,p.distance(ray,1,1,0,0,0,4,1),1e-8);
        assertEquals(1-1072./4095,p.distance(ray,1,1,0,0,0,48,1),1e-8);
        assertThrows(IOException.class,()->PoseProfile.read(trajectory(1)));
        assertThrows(IOException.class,()->PoseProfile.read(trajectory(3)));
    }

    @Test void fineStaticCoordinatesDoNotExpandAnEdge() throws IOException {
        double edge=1228.6/4095;
        var face=new Surface(new double[]{0,0,0,edge,0,0,edge,1,0},new int[]{0,1,2});
        Surface[] frames=new Surface[9];
        Arrays.fill(frames,face);
        var profile=PoseProfile.read(PoseProfile.encode(frames,1,1));
        var outside=new Ray(new Vec(edge+.00005,.4,1),new Vec(0,0,-1),2);
        var inside=new Ray(new Vec(edge-.00005,.4,1),new Vec(0,0,-1),2);
        assertFalse(Double.isFinite(profile.distance(outside,1,1,0,0,0)));
        assertEquals(1,profile.distance(inside,1,1,0,0,0),1e-6);
        var large=PoseProfile.read(PoseProfile.encode(frames,.1,1));
        assertEquals(1,large.distance(inside,.1,1,0,0,0),1e-6);
    }

    @Test void denseTrajectoriesRetainMotionWithinWireLimit() throws IOException {
        int faces=256;
        var frames=new short[PoseProfile.FRAMES][MotionCurves.TICKS][];
        var random=new java.util.Random(42);
        for(int tick=0;tick<MotionCurves.TICKS;tick++){
            short[] row=new short[faces*9];
            for(int j=0;j<row.length;j++){
                int base=switch(j%9){case 3,7 -> 4095;default -> 0;};
                if(tick>0)base+=(j%3==0?8190:0)+random.nextInt(3001)-1500;
                row[j]=(short)base;
            }
            for(var angle:frames)angle[tick]=row;
        }
        byte[] bytes=MotionCurves.encode(frames,true,12,0);
        assertTrue(bytes.length<=PoseProfile.MAX_BYTES);
        var profile=PoseProfile.read(bytes);
        assertTrue(profile.moving() && profile.followsAge());
        assertTrue(profile.faces()>=faces/3 && profile.faces()<faces);
        var ray=new Ray(new Vec(.25,.25,2),new Vec(0,0,-1),4);
        assertEquals(2,profile.distance(ray,1,1,0,0,0,0,1),.001);
        assertFalse(Double.isFinite(profile.distance(ray,1,1,0,0,0,12,1)));
    }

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
