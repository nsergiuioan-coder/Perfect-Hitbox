package perfecthitbox;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WalkTransitionTest {
    private static Surface triangle(double x,double z){
        return new Surface(new double[]{x,0,z, x+.2,0,z, x,1,z},new int[]{0,1,2});
    }
    private static byte[] record(boolean complete)throws IOException{
        var samples=new TransitionGeometry();
        for(int i=0;i<MotionCurves.TICKS;i++){
            double z=i/100.;
            samples.add(i+1,triangle(0,z),1,1,0);
            if(complete || i!=3)samples.walking(triangle(.2+i*.01,z));
        }
        return samples.encode();
    }
    @Test void movementReplacesTheRestingSurface()throws IOException{
        var transition=WalkTransition.read(record(true));
        assertTrue(transition.walking());
        var rest=new Ray(new Vec(.05,.2,-1),new Vec(0,0,1),2);
        var moved=new Ray(new Vec(.45,.2,-1),new Vec(0,0,1),2);
        var walk=new RemoteMotion.Walk(WalkTransition.SPEED,10);
        assertEquals(1.13,transition.distance(rest,1,1,0,13,null),.001);
        assertEquals(Double.POSITIVE_INFINITY,transition.distance(rest,1,1,0,13,walk));
        assertEquals(1.13,transition.distance(moved,1,1,0,13,walk),.001);
        assertEquals(Double.POSITIVE_INFINITY,transition.distance(moved,1,1,0,13,null));
    }
    @Test void partialProbesKeepLegacyGeometryAndInvalidEnvelopesFail()throws IOException{
        var legacy=record(false);
        assertFalse(WalkTransition.read(legacy).walking());
        assertTrue(PoseProfile.read(legacy).followsAge());
        byte[] bad=record(true);
        bad[4]=bad[5]=-1;
        assertThrows(IOException.class,()->WalkTransition.read(bad));
        assertThrows(IOException.class,()->WalkTransition.read(new byte[PoseProfile.MAX_BYTES+1]));
    }
    @Test void limbDisplacementRotatesWithTheBodySurface()throws IOException{
        var frames=new TransitionGeometry();
        for(int i=1;i<=MotionCurves.TICKS;i++){
            Surface base=triangle(0,0),probe=triangle(.5,0);
            if(i>=10)for(var mesh:new Surface[]{base,probe}){
                double[] v=mesh.xyz();
                for(int j=0;j<v.length;j+=3){
                    double x=v[j];
                    v[j]=-v[j+1];
                    v[j+1]=x;
                }
            }
            frames.add(i,base,1,1,0);
            frames.walking(probe);
        }
        var transition=WalkTransition.read(frames.encode());
        var ray=new Ray(new Vec(-.25,.55,-1),new Vec(0,0,1),2);
        assertEquals(1,transition.distance(ray,1,1,0,20,new RemoteMotion.Walk(WalkTransition.SPEED,1)),.001);
        assertEquals(Double.POSITIVE_INFINITY,transition.distance(ray,1,1,0,20,null));
    }
    @Test void excessiveDisplacementPreservesTheOriginalRecording()throws IOException{
        var frames=new TransitionGeometry();
        for(int i=1;i<=MotionCurves.TICKS;i++){
            frames.add(i,triangle(0,0),1,1,0);
            frames.walking(triangle(i==17?5:.25,0));
        }
        var data=frames.encode();
        assertFalse(WalkTransition.read(data).walking());
        var ray=new Ray(new Vec(.05,.2,-1),new Vec(0,0,1),2);
        assertEquals(1,PoseProfile.read(data).distance(ray,1,1,0,0,0,16,1),.001);
    }
    @Test void interpolatedDistanceAdvancesLimbsAndAnIncompleteHistoryIsRejected(){
        var motion=new RemoteMotion();
        for(int i=1;i<=5;i++){
            double x=i>=3?.3:0;
            motion.record(i,x,0,0,x,0,0,0,0);
        }
        var frames=new int[]{1,2,3,4,5};
        var expected=new Vec(.3,0,0);
        var walk=motion.walk(5,1,frames,.3,0,0,1,false,expected);
        assertNotNull(walk);
        assertEquals(.3136,walk.speed(),.00001);
        assertEquals(.7296,walk.phase(),.00001);
        assertNull(motion.walk(5,1,new int[]{3,4,5},.3,0,0,1,false,expected));
        assertNull(motion.walk(5,1,frames,.3,0,0,1,false,new Vec(.1,0,0)));
    }
    @Test void receiptHistoryOutlivesTheShortMotionWindow(){
        var window=new FrameWindow();
        for(int i=1;i<=34;i++){
            window.issue(i,i,100+i);
            assertTrue(window.acknowledge(i,i));
        }
        assertEquals(34,window.walkFrames(1,33).length);
        assertNull(window.walkFrames(1,20));
        window.issue(38,38,138);
        assertNull(window.walkFrames(1,37));
    }
}
