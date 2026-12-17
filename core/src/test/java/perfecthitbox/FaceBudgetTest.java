package perfecthitbox;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FaceBudgetTest {
    @Test void exteriorDetailBeatsRedundantInteriorFaces()throws Exception{
        double[] xyz={0,0,0,2,0,0,0,2,0, 3,0,0,3.3,0,0,3,.3,0};
        int[] ix=new int[(PoseProfile.MAX_FACES+1)*3];
        for(int i=0;i<ix.length;i++)ix[i]=i%3;
        for(int i=0;i<3;i++)ix[ix.length-3+i]=3+i;
        var mesh=new Surface(xyz,ix);
        var limited=new FaceBudget(mesh).select(mesh,PoseProfile.MAX_FACES);
        assertTrue(Direct.first(new Ray(new Vec(3.05,.05,1),new Vec(0,0,-1),2),limited,2).isPresent());
        assertTrue(Direct.first(new Ray(new Vec(.4,.4,1),new Vec(0,0,-1),2),limited,2).isPresent());
    }
    private static Surface pair(double a,double b) {
        return new Surface(new double[]{0,0,0,a,0,0,0,a,0, 0,0,1,b,0,1,0,b,1},new int[]{0,1,2,3,4,5});
    }
    @Test void maintainsIdentityWhenSizesChange() throws IOException {
        var budget=new FaceBudget(pair(.2,1));
        assertArrayEquals(new int[]{3,4,5},budget.select(pair(1,.2),1).indices());
        assertThrows(IOException.class,()->budget.select(new Surface(new double[0],new int[0]),1));
        assertThrows(IOException.class,()->budget.select(pair(.2,1),PoseProfile.MAX_FACES+1));
    }
    @Test void collapsedSlotsOnlyInRecording(){
        for(boolean preserve:new boolean[]{false,true}){
            var batch=new Assembler.Batch(null,preserve);
            var sink=batch.open(Assembler.Mode.TRIANGLES);
            for(int i=0;i<3;i++)sink.accept(0,0,0);
            sink.accept(0,0,0);sink.accept(1,0,0);sink.accept(0,1,0);
            var mesh=batch.finish();
            assertEquals(preserve?2:1,mesh.faceCount());
            var ray=new Ray(new Vec(.1,.1,1),new Vec(0,0,-1),2);
            assertEquals(1.,Direct.first(ray,mesh,2).orElseThrow().distance());
        }
    }
    @Test void rigidProfileKeepsServerBounds() throws IOException {
        int[] ix=new int[3000*3];
        for(int i=0;i<ix.length;i++)ix[i]=i%3;
        var large=new Surface(pair(1,1).xyz(),ix);
        byte[] bytes=FaceBudget.rigid(large,1,1,true);
        assertTrue(bytes.length<=PoseProfile.MAX_BYTES);
        var data=PoseProfile.read(bytes);
        assertFalse(data.moving());
        assertEquals(PoseProfile.MAX_FACES,data.faces());
        assertEquals(1.,data.distance(new Ray(new Vec(.2,.2,1),new Vec(0,0,-1),2),1,1,0,0,0),.001);
        assertThrows(IOException.class,()->FaceBudget.rigid(pair(9,1),1,1,true));
        assertThrows(IOException.class,()->new FaceBudget(pair(0,0)));
        assertThrows(IOException.class,()->new FaceBudget(pair(Double.NaN,1)));
        assertEquals(RenderPass.SKIP,RenderPass.classify("glint",RenderPass.BODY));
    }
}
