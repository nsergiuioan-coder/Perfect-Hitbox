package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StaticVisualTest {

    static Surface model(double x){
        return new Surface(new double[]{-.5,0,0,.5,0,0,.5,1,0,-.5,1,0,.6+x,.2,0,.8+x,.2,0,.8+x,.4,0,.6+x,.4,0},
            new int[]{0,1,2,0,2,3,4,5,6,4,6,7});
    }
    static Surface duo(double first,double second){
        var a=model(first);
        var b=model(second);
        var xyz=java.util.Arrays.copyOf(a.xyz(),a.xyz().length*2);
        var ids=java.util.Arrays.copyOf(a.indices(),a.indices().length*2);
        System.arraycopy(b.xyz(),0,xyz,a.xyz().length,b.xyz().length);
        for(int i=0;i<b.indices().length;i++)ids[i+a.indices().length]=b.indices()[i]+a.xyz().length/3;
        return new Surface(xyz,ids);
    }
    static byte[] profile(boolean mixed)throws Exception{
        var surfaces=new Surface[9];
        for(int i=0;i<9;i++)surfaces[i]=duo(.2,mixed && i==8?.4:.2);
        return PoseProfile.encode(surfaces,1,1);
    }
    @Test void requireMatchingMasksAndTrajectories()throws Exception{
        var data=profile(false);
        var a=MotionCurves.quantize(duo(0,0),1,1);
        var b=MotionCurves.quantize(duo(.2,.2),1,1);
        var c=MotionCurves.quantize(duo(.2,0),1,1);
        var tagged=PoseProfile.read(PoseProfile.markUnstable(data,new short[][]{a,b}));
        assertTrue(tagged.visualCandidate() && !tagged.moving());
        assertTrue(tagged.visualCopies(24)==1 && tagged.visualCopies(12)==2 && tagged.visualCopies(6)==0);
        assertTrue(tagged.reference(1,1,0,0,0).indices().length==24);
        assertTrue(tagged.reference(1,1,0,0,0,12).indices().length==12);
        assertTrue(tagged.reference(1,1,0,0,0,9)==null);
        var align=tagged.align(model(0),1,1,0,0,0);
        assertTrue(align!=null);
        assertTrue(Math.abs(align.frame(model(0)).apply(model(0)).xyz()[12]-.8)<.001);
        var badMask=PoseProfile.read(PoseProfile.markUnstable(data,new short[][]{a,c}));
        assertTrue(badMask.visualCopies(12)==0 && badMask.align(model(0),1,1,0,0,0)==null);
        var badSlot=PoseProfile.read(PoseProfile.markUnstable(profile(true),new short[][]{a,b}));
        assertTrue(badSlot.visualCopies(12)==0);
        java.util.Arrays.fill(b,(short)1200);
        assertSame(data,PoseProfile.markUnstable(data,new short[][]{a,b}));
    }
    @Test void skippedQuadsKeepTheirOriginalSlotsAndOrder(){
        var source=model(0);
        var frame=VisualAlignment.create(source,model(.2)).frame(source);
        int[] slots={0,1,2,3,4,5,-1,-1,-1,-1,-1,-1,6,7,8,9,10,11};
        var mapped=frame.expand(slots);
        for(int i=0;i<slots.length;i++)assertEquals(frame.transform(slots[i]),mapped.transform(i));
        assertNotNull(mapped.transform(12));
        assertNull(mapped.transform(8));
        slots[12]=7;
        assertNull(frame.expand(slots));
        assertNull(frame.expand(new int[]{0,1,2}));
        assertTrue(Assembler.collapsed(source.xyz(),0,1,0));
        assertFalse(Assembler.collapsed(source.xyz(),0,1,2));
    }
    @Test void leaveUnsupportedAndExcessiveOffsetsUntouched()throws Exception{
        var data=profile(false);
        var raw=PoseProfile.read(data);
        assertFalse(raw.repeatedBody());
        assertNull(raw.align(model(0),1,1,0,0,0));
        var tagged=PoseProfile.read(PoseProfile.markUnstable(data,new short[][]{
            MotionCurves.quantize(duo(0,0),1,1),MotionCurves.quantize(duo(.2,.2),1,1)}));
        assertNull(tagged.align(model(-2),1,1,0,0,0));
    }
}
