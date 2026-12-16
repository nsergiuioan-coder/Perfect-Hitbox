package perfecthitbox;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PreparedPoseTest {
    @Test void onlySingleFullyPreparedTranslucentBodyCanBePromoted() {
        String t="entity_translucent";
        assertTrue(RenderPass.provisional(t,RenderPass.BODY,true,true));
        assertFalse(RenderPass.provisional(t,RenderPass.BODY,false,true));
        assertFalse(RenderPass.provisional(t,RenderPass.AMBIGUOUS,true,true));
        assertFalse(RenderPass.provisional(t,RenderPass.SKIP,true,true));
        assertFalse(RenderPass.provisional(t,RenderPass.BODY,true,false));
        assertFalse(RenderPass.provisional(t+"_cull",RenderPass.BODY,true,true));
        assertEquals(RenderPass.AMBIGUOUS,RenderPass.classify(t,RenderPass.BODY));
        assertTrue(RenderPass.acceptProvisional(1,true,false,false));
        assertFalse(RenderPass.acceptProvisional(2,true,false,false));
        assertFalse(RenderPass.acceptProvisional(1,false,false,false));
        assertFalse(RenderPass.acceptProvisional(1,true,true,false));
        assertFalse(RenderPass.acceptProvisional(1,true,false,true));
    }

    @Test void preparedAndStreamedShareFrameBudget() {
        var store=new PoseStore(2,120);
        var a=new PoseKey(1,UUID.randomUUID(),1,1);
        var b=new PoseKey(1,UUID.randomUUID(),1,1);
        assertTrue(store.reserve(a,100));
        assertTrue(store.current(a).isEmpty());
        assertTrue(store.contains(a));
        assertFalse(store.reserve(b,21));
        store.put(b,new Surface(new double[3],new int[0]));
        assertFalse(store.contains(b));
        assertTrue(store.reserve(a,96));
        store.put(b,new Surface(new double[3],new int[0]));
        assertTrue(store.contains(b));
        store.advance(2);
        assertTrue(store.contains(a));
        assertFalse(store.contains(new PoseKey(1,a.entity(),1,2)));
        store.advance(3);
        assertFalse(store.contains(a));
        assertThrows(IllegalArgumentException.class,()->store.reserve(a,-1));
    }

    @Test void conservativeEdgeAndWall() {
        var ray=new Ray(new Vec(1,0,0),new Vec(0,0,1),2);
        assertTrue(BoxTest.mayHit(ray,2,-1,-1,2,1,1,2));
        assertTrue(BoxTest.mayHit(ray,3,-1,-1,2,.99999f,1,2));
        assertFalse(BoxTest.mayHit(ray,1,-1,-1,2,1,1,2));
        assertFalse(BoxTest.mayHit(ray,3,-1,-1,2,.5f,1,2));
        var back=new Ray(new Vec(0,0,4),new Vec(0,0,-1),2);
        assertTrue(BoxTest.mayHit(back,3,-1,-1,2,1,1,2));
        assertTrue(BoxTest.mayHit(back,3,Float.NaN,-1,2,1,1,2));
    }
}
