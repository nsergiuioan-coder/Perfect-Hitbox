package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisualDynamicsTest {
    private static Surface draw(double offset){
        int[] ids=new int[36];
        double[] xyz=new double[3*ids.length];
        int[] order={0,1,2,0,2,3};
        for(int i=0;i<ids.length;i++){
            int p=i/6,k=order[i%6];
            ids[i]=i;
            xyz[3*i]=p*.3+(k==1 || k==2?.09:0);
            xyz[3*i+1]=(p>=4?offset:0)+(k>1?.09:0);
        }
        return new Surface(xyz,ids);
    }

    private static byte[] trajectory(boolean damping)throws Exception{
        var frames=new short[9][MotionCurves.TICKS][];
        for(int i=0;i<MotionCurves.TICKS;i++){
            double shift=damping?.25/(i+1):(i%2)*.25;
            for(int j=0;j<9;j++)frames[j][i]=MotionCurves.quantize(draw(shift),1,1);
        }
        return MotionCurves.encode(frames,true,1,0,false,false,null);
    }

    @Test void onlyDampedAppendagesReceiveACorrection()throws Exception{
        var profile=PoseProfile.read(trajectory(true));
        var dynamics=profile.dynamics();
        assertNotNull(dynamics);
        assertNull(PoseProfile.read(trajectory(false)).dynamics());
        var src=draw(.32);
        var target=profile.reference(1,1,0,0,5);
        var frame=dynamics.frame(src,target);
        assertNotNull(frame);
        assertNull(frame.transform(0));
        assertEquals(target.xyz()[73],frame.apply(src).xyz()[73],1e-5);
        assertEquals(.32,src.xyz()[73]);
        assertFalse(dynamics.accepts(12));
        src.xyz()[3]=Double.NaN;
        assertNull(dynamics.frame(src,target));
    }

    @Test void visualPayloadExcludesAlternatesAndOtherSelectors()throws Exception{
        var base=trajectory(true);
        var alt=trajectory(false);
        var pair=PoseBundle.pack(base,7,alt);
        assertArrayEquals(base,PoseBundle.read(pair).visualBase(pair));
        var unsupported=PoseBundle.pack(base,PoseBundle.BYTE_FLAG+3,alt);
        assertNull(PoseBundle.read(unsupported).visualBase(unsupported));
    }
}
