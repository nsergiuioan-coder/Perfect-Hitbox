package perfecthitbox;

import java.util.Arrays;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IdMotionTest {
    private record Clip(short[][] reference,int[] ids,short[][] probes){
        IdMotion infer(){return IdMotion.infer(reference,ids,probes);}
    }

    private static Clip clip(int stride,IntFunction<short[]> sample){
        int[] ids=IdMotion.probeIds();
        short[][] ref=new short[MotionCurves.TICKS][],probes=new short[ids.length][];
        for(int i=0;i<ref.length;i++)ref[i]=sample.apply(i);
        for(int i=0;i<ids.length;i++)probes[i]=sample.apply(stride*ids[i]);
        return new Clip(ref,ids,probes);
    }

    private static Clip articulated(double period,int stride){
        return clip(stride,t->{
            float angle=(t+1)*(float)(2*Math.PI/period);
            return new short[]{(short)Math.round(2300*Math.cos(angle)),
                (short)Math.round(800*Math.sin(2*angle+.19)),
                (short)Math.round(-700*Math.sin(angle)-300*Math.cos(3*angle)),
                0,100,150,0,40,150};
        });
    }

    private static void verify(double period,int stride){
        var clock=articulated(period,stride).infer();
        assertNotNull(clock);
        assertEquals(stride,clock.stride());
        assertEquals(period,clock.period(),.0001);
        for(int id:new int[]{0,37,226,1941,9973})for(int elapsed:new int[]{0,48,171,9102}){
            double expected=(id*stride+elapsed)%period;
            double actual=clock.phase(id,elapsed);
            assertTrue(actual>=0 && actual<clock.period());
            assertEquals(0,Math.IEEEremainder(actual-expected,period),.04);
        }
    }

    @Test void learnsFractionalPeriodsAndMultipleHarmonics(){
        verify(48.3187,3);
        verify(36.73,1);
        verify(21.32,7);
        verify(24,3);
    }

    @Test void rejectsUninformativeAmbiguousOrNonperiodicSignals(){
        assertNull(clip(1,t->new short[]{123}).infer());
        assertNull(clip(1,t->new short[]{(short)(t%4)}).infer());
        assertNull(articulated(36.73,0).infer());
        assertNull(clip(1,t->new short[]{(short)(t*10)}).infer());
        // Strides 7 and 13 are indistinguishable for cosine at age one,
        // but predict different poses once the clock starts advancing.
        assertNull(clip(7,t->new short[]{(short)Math.round(4095*Math.cos(t*Math.PI/10))}).infer());
    }

    @Test void heldOutProbeMustAgreeEvenOnAnOtherwiseStaticAxis(){
        Clip clip=articulated(36.73,1);
        clip.probes[clip.ids.length-1][6]=1500;
        assertNull(clip.infer());
    }

    @Test void rejectsIncompleteOrInconsistentInputs(){
        Clip clip=articulated(36.73,1);
        assertNull(IdMotion.infer(Arrays.copyOf(clip.reference,48),clip.ids,clip.probes));
        assertNull(IdMotion.infer(clip.reference,Arrays.copyOf(clip.ids,5),Arrays.copyOf(clip.probes,5)));
        clip.ids[1]=clip.ids[0];
        assertNull(clip.infer());
        assertEquals(2,IdMotion.probeIds()[1]);
        clip.probes[2]=new short[8];
        assertNull(IdMotion.infer(clip.reference,IdMotion.probeIds(),clip.probes));
    }

    @Test void boundedClockHandlesLargeAndNegativeIds(){
        var clock=new IdMotion(31,16);
        assertEquals((17L*Integer.MAX_VALUE)%31,clock.phase(Integer.MAX_VALUE,Integer.MAX_VALUE));
        assertEquals(16,clock.phase(-1,1));
        assertThrows(IllegalArgumentException.class,()->new IdMotion(Double.NaN,2));
        assertThrows(IllegalArgumentException.class,()->new IdMotion(50,2));
        assertThrows(IllegalArgumentException.class,()->new IdMotion(27,0));
    }
}
