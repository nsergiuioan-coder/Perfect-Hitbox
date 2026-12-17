package perfecthitbox;

import java.io.IOException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FaceBudgetDuplicateTest {
    // Separate vertex buffers and a different vertex order on each pass.
    private static Surface layers(int count,int passes){
        int[][] permutations={{0,1,2},{1,2,0},{2,1,0},{0,2,1}};
        double[] xyz=new double[count*passes*9];
        int[] ix=new int[count*passes*3];
        for(int pass=0;pass<passes;pass++)for(int i=0;i<count;i++){
            int face=pass*count+i;
            double z=i/1024.,side=i==count-1?.01:1;
            double[] points={pass==0?0.:-0.,0,z, side,0,z, 0,side,z};
            System.arraycopy(points,0,xyz,face*9,9);
            for(int j=0;j<3;j++)ix[3*face+j]=3*face+permutations[pass][j];
        }
        return new Surface(xyz,ix);
    }

    @Test void fourPassesKeepEveryDistinctTriangleBeforeRepeating() throws IOException {
        int count=992;
        var mesh=layers(count,4);
        var budget=new FaceBudget(mesh);
        var selected=budget.select(mesh,PoseProfile.MAX_FACES);
        assertSame(mesh.xyz(),selected.xyz());
        assertEquals(PoseProfile.MAX_FACES,selected.faceCount());
        boolean[] seen=new boolean[count];
        for(int i=0;i<count;i++){
            int face=selected.indices()[3*i]/3%count;
            assertFalse(seen[face],"Repeated a face before covering every surface");
            seen[face]=true;
        }
        int[] copies=new int[count];
        for(int i=0;i<selected.faceCount();i++)copies[selected.indices()[3*i]/3%count]++;
        assertTrue(Arrays.stream(copies).allMatch(n->n==1 || n==2));
    }

    @Test void almostCoincidentSurfacesStayDistinct() throws IOException {
        var mesh=layers(300,4);
        // Same coordinates as the first triangle except for a tiny change
        // in depth. Rounding the key would group these distinct surfaces.
        for(int pass=0;pass<4;pass++){
            int base=9*(pass*300+299);
            for(int j=0;j<3;j++)mesh.xyz()[base+3*j+2]=1e-10;
            mesh.xyz()[base+3]=mesh.xyz()[base+7]=1;
        }
        var selected=new FaceBudget(mesh,false).select(mesh,300);
        assertTrue(Arrays.stream(selected.indices()).anyMatch(i->mesh.xyz()[3*i+2]==1e-10));
        assertEquals(300,Arrays.stream(selected.indices()).map(i->i/3%300).distinct().count());
    }

    @Test void spareSlotsCanSeparateInLaterPosesWithoutChangingIdentity() throws IOException {
        var first=layers(300,4);
        var budget=new FaceBudget(first,false);
        var initial=budget.select(first,600);
        var moved=layers(300,4);
        // Move only the small triangle of pass two away from its original.
        int face=599;
        for(int j=0;j<3;j++)moved.xyz()[face*9+3*j]+=3;
        var next=budget.select(moved,600);
        assertArrayEquals(initial.indices(),next.indices());
        var ray=new Ray(new Vec(3.002,.002,1),new Vec(0,0,-1),2);
        assertTrue(Direct.first(ray,initial,2).isEmpty());
        assertTrue(Direct.first(ray,next,2).isPresent());
    }

    @Test void matchingTheBudgetKeepsTheOriginalBuffersAndOrder() throws IOException {
        var mesh=layers(PoseProfile.MAX_FACES/4,4);
        var saved=mesh.indices().clone();
        assertSame(mesh,new FaceBudget(mesh).select(mesh,PoseProfile.MAX_FACES));
        assertArrayEquals(saved,mesh.indices());
    }
}
