package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisualPulseTest {
    private static Surface draw(double offset,boolean opposed){
        // Two fixed panels and four articulated ones. Duplicated quad
        // corners are intentional to exercise component reconstruction.
        int[] indices=new int[36];
        double[] xyz=new double[108];
        double[] dx={0,0,1,-1,0,0},dy={0,0,0,0,1,-1};
        int[] corners={0,1,2,0,2,3};
        for(int p=0;p<6;p++)for(int k=0;k<6;k++){
            int i=p*6+k;
            indices[i]=i;
            xyz[3*i]=p*.3+offset*(opposed?dx[p]:p>=2?1:0)+(corners[k]==1 || corners[k]==2?.08:0);
            xyz[3*i+1]=.5+offset*(opposed?dy[p]:0)+(corners[k]>=2?.08:0);
        }
        return new Surface(xyz,indices);
    }

    private static VisualPulse train(boolean opposed){
        var detector=new VisualPulse();
        for(int i=0;i<3;i++){
            detector.observe(draw(i==1?.18:.02,opposed),draw(0,true),i);
            detector.observe(draw(.5,true),draw(0,true),i);
        }
        return detector;
    }

    @Test void followsLiveExtensionWithoutChangingBodyNormalsOrSource(){
        var detector=train(true);
        assertTrue(detector.active());
        var src=draw(.25,true);
        var target=draw(.05,true);
        var f=detector.frame(src,target);
        assertNotNull(f);
        assertArrayEquals(target.xyz(),f.apply(src).xyz(),1e-10);
        assertArrayEquals(draw(.25,true).xyz(),src.xyz());
        assertNull(f.transform(0));
        var n=new Vec(.7,.12,.02);
        assertEquals(n,f.transform(12).normal(n));
    }

    @Test void changingReferenceCannotEnrollPartsButConsistentRecordedMotionCan(){
        var detector=new VisualPulse();
        var body=draw(0,true);
        detector.observe(body,body,1,false);
        detector.observe(body,draw(.18,true),2,true);
        detector.observe(body,body,3,true);
        assertFalse(detector.active());
        detector.observe(body,draw(.18,true),4,true);
        assertTrue(detector.active());
        var aligned=detector.frame(body,draw(.18,true));
        assertArrayEquals(draw(.18,true).xyz(),aligned.apply(body).xyz(),1e-10);
    }

    @Test void rejectsDriftMissingTicksAndDistortion(){
        assertFalse(train(false).active());
        var drift=new VisualPulse();
        var skipped=new VisualPulse();
        for(int i=0;i<18;i++){
            drift.observe(draw(i*.01,true),draw(0,true),i);
            skipped.observe(draw((i&1)*.15,true),draw(0,true),2*i);
        }
        assertTrue(drift.done() && !drift.active());
        assertTrue(skipped.done() && !skipped.active());
        var detector=train(true);
        var bent=draw(.15,true);
        bent.xyz()[41]+=.1;
        assertNull(detector.frame(bent,draw(0,true)));
        assertNull(detector.frame(draw(.2,false),draw(0,true)));
        assertNull(detector.frame(draw(.2,true),draw(.1,false)));
        assertNull(detector.frame(draw(.1,true),draw(3,true)));
    }
}
