package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisualAlignmentTest {
    private static Surface actor(){
        return new Surface(new double[]{
            -.5,0,0, .5,0,0, .5,1,0, -.5,1,0,
            .6,.2,0, .8,.2,0, .8,.4,0, .6,.4,0
        },new int[]{0,1,2,0,2,3,4,5,6,4,6,7});
    }
    private static Surface shift(Surface m,double dx){
        var v=m.xyz().clone();
        for(int p=12;p<v.length;p+=3)v[p]+=dx;
        return new Surface(v,m.indices().clone());
    }
    private static Surface turn(Surface mesh,int start){
        var v=mesh.xyz().clone();
        for(int i=start;i<v.length;i+=3){
            double x=v[i];
            v[i]=-v[i+1]+.5;
            v[i+1]=x+.25;
        }
        return new Surface(v,mesh.indices().clone());
    }
    private static Surface flattened(Surface m){
        double[] a=new double[m.indices().length*3];
        int[] ids=new int[m.indices().length];
        for(int i=0;i<ids.length;i++){
            System.arraycopy(m.xyz(),m.indices()[i]*3,a,i*3,3);
            ids[i]=i;
        }
        return new Surface(a,ids);
    }

    @Test void localInstanceVariationSurvivesAQuietFirstComparison()throws Exception{
        var frames=new short[9][MotionCurves.TICKS][];
        for(var row:frames)for(int t=0;t<row.length;t++)
            row[t]=MotionCurves.quantize(shift(actor(),.1+t*.002),1,1);
        var first=frames[4][0];
        var close=first.clone();
        close[18]+=12;
        assertFalse(PoseProfile.needsInstanceProbes(first,first));
        assertFalse(PoseProfile.needsInstanceProbes(first,close));
        var later=first.clone();
        later[18]+=13;
        assertTrue(PoseProfile.needsInstanceProbes(first,later));
        assertFalse(PoseProfile.needsInstanceProbes(first,new short[9]));
        var broad=first.clone();
        for(int i=0;i<broad.length;i++)broad[i]+=2;
        assertTrue(PoseProfile.needsInstanceProbes(first,broad));
        byte[] base=MotionCurves.encode(frames,true,12,0);
        assertSame(base,PoseProfile.markUnstable(base,new short[][]{first,close}));
        byte[] tagged=PoseProfile.markUnstable(base,new short[][]{first,close,later});
        assertTrue(PoseProfile.read(tagged).visualCandidate());
        assertSame(base,PoseProfile.markUnstable(base,new short[][]{first,broad,broad}));
    }

    @Test void visualMetadataOnlyMarksUnstableCornersAndLeavesAuthorityUnchanged()throws Exception{
        var original=actor();
        var frames=new short[9][MotionCurves.TICKS][];
        for(var row:frames)for(int t=0;t<row.length;t++)
            row[t]=MotionCurves.quantize(shift(original,.1+t*.002),1,1);
        byte[] base=MotionCurves.encode(frames,true,12,0);
        short[] same=frames[0][0],other=frames[0][20];
        assertSame(base,PoseProfile.markUnstable(base,new short[][]{same,same}));
        assertSame(base,PoseProfile.markUnstable(base,new short[][]{same,new short[5]}));
        byte[] tagged=PoseProfile.markUnstable(base,new short[][]{same,other});
        var authority=PoseProfile.read(base);
        var profile=PoseProfile.read(tagged);
        assertFalse(authority.visualCandidate());
        assertTrue(profile.visualCandidate());
        var alignment=profile.align(original,1,1,0,0,0);
        assertNotNull(alignment);
        assertArrayEquals(shift(original,.1).xyz(),alignment.frame(original).apply(original).xyz(),.001);
        assertNull(profile.align(original,0,1,0,0,0));
        for(int i=0;i<100;i++){
            Ray ray=new Ray(new Vec(i*.01,.3,-1),new Vec(0,0,1),2);
            assertEquals(authority.distance(ray,1,1,0,0,0,i,1),profile.distance(ray,1,1,0,0,0,i,1));
        }
        assertThrows(java.io.IOException.class,()->PoseProfile.scaled(tagged,1));
        for(int bad:new int[]{0,0xff}){
            byte[] malformed=tagged.clone();
            malformed[7]=(byte)bad;
            assertThrows(java.io.IOException.class,()->PoseProfile.read(malformed));
        }
    }

    @Test void correctionFollowsBodyAndPreservesAnimation(){
        var original=actor();
        var reference=shift(original,.1);
        var alignment=VisualAlignment.create(original,flattened(reference),shift(original,-.1));
        assertNotNull(alignment);
        original.xyz()[0]=99;
        reference.xyz()[14]=99;
        var later=turn(shift(actor(),.04),0);
        var before=later.xyz().clone();
        var frame=alignment.frame(later);
        assertNotNull(frame);
        var moved=frame.apply(later);
        assertArrayEquals(turn(shift(actor(),.14),0).xyz(),moved.xyz(),1e-10);
        assertArrayEquals(before,later.xyz());
        assertNotSame(moved.xyz(),later.xyz());
        assertArrayEquals(moved.indices(),later.indices());
        assertNull(frame.transform(0));
        assertNull(frame.transform(-1));
        assertNull(frame.transform(12));
        assertNotNull(frame.transform(6));
        assertSame(frame.transform(6),frame.transform(9));
    }

    @Test void rotationAffectsNormalsWithoutTranslation(){
        var src=flattened(actor());
        var dst=turn(actor(),12);
        var alignment=VisualAlignment.create(src,dst);
        assertNotNull(alignment);
        var frame=alignment.frame(src);
        assertNotNull(frame);
        assertArrayEquals(flattened(dst).xyz(),frame.apply(src).xyz(),1e-10);
        var t=frame.transform(6);
        Vec n=t.normal(new Vec(1,0,0));
        assertEquals(0,n.x(),1e-10);
        assertEquals(1,n.y(),1e-10);
        assertEquals(0,n.z(),1e-10);
        assertEquals(.5,t.point(new Vec(0,0,0)).x(),1e-10);
        assertSame(t,frame.transform(11));
    }

    @Test void rejectsUnverifiedOrUnboundedMappings(){
        var src=actor();
        var ref=shift(src,.1);
        assertNull(VisualAlignment.create(src,src));
        assertNull(VisualAlignment.create(src,ref,src));
        assertNull(VisualAlignment.create(src,shift(src,3)));
        assertNull(VisualAlignment.create(src,turn(src,0)));
        assertNull(VisualAlignment.create(src,shift(src,Double.NaN)));
        assertNull(VisualAlignment.create(src,new Surface(src.xyz(),new int[]{1,2,3})));
        assertNull(VisualAlignment.create(null,ref));
        var broken=shift(src,.1);
        broken.indices()[1]=100;
        assertNull(VisualAlignment.create(src,broken));
        var flat=flattened(src);
        for(int i=0;i<flat.xyz().length;i++)flat.xyz()[i]=0;
        assertNull(VisualAlignment.create(flat,ref));
    }

    @Test void refusesStretchingAndChangedTopology(){
        var src=actor();
        var ref=shift(src,.1);
        var alignment=VisualAlignment.create(src,ref);
        assertNotNull(alignment);
        ref.xyz()[12]+=.2;
        assertNull(VisualAlignment.create(src,ref));
        assertNull(alignment.frame(ref));
        assertNull(alignment.frame(new Surface(src.xyz(),new int[]{1,2,3})));
        assertNull(alignment.frame(shift(src,Double.POSITIVE_INFINITY)));
        var moved=actor();
        moved.xyz()[0]+=.15;
        assertNull(alignment.frame(moved));
    }
}
