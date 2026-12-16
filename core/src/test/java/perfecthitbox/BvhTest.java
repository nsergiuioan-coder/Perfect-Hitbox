package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class BvhTest {
    private static final UUID FIRST = new UUID(0, 1), SECOND = new UUID(0, 2);
    private static final Vec ZERO = new Vec(0,0,0);
    private static final Ray RAY = new Ray(new Vec(11,0,0), new Vec(0,0,1), 8);

    private static Surface wing(double z) {
        return new Surface(new double[]{10,-1,z, 12,-1,z, 11,2,z}, new int[]{0,1,2});
    }

    @Test void identicalToDirect() {
        var random = new Random(424242);
        Bvh tree = null;
        for (int step=0; step<10; step++) {
            var stream = new Assembler(Assembler.Mode.TRIANGLES);
            for (int i=0; i<384; i++)
                stream.accept(random.nextGaussian(), random.nextGaussian(), 3+random.nextGaussian());
            var mesh = stream.finish();
            if (tree == null) tree = Bvh.build(mesh);
            else tree.refit(mesh);
            for (int i=0; i<1000; i++) {
                double x = random.nextGaussian(), y = random.nextGaussian();
                double n = Math.sqrt(x*x+y*y+9);
                var ray = new Ray(ZERO, new Vec(x/n, y/n, 3/n), random.nextDouble(8));
                double wall = random.nextDouble(9);
                var expected = Direct.first(ray, mesh, wall);
                var actual = tree.first(ray, wall);
                assertEquals(expected.map(Hit::face), actual.map(Hit::face));
                if (expected.isPresent())
                    assertEquals(expected.get().distance(), actual.get().distance(), 1e-6);
            }
        }
    }

    @Test void wingMissesParent() {
        var index = new SurfaceIndex();
        index.put(FIRST, ZERO, wing(8));
        assertEquals(8, index.first(RAY, 9).orElseThrow().hit().distance());
    }

    @Test void nearestEntityWins() {
        var index = new SurfaceIndex();
        index.put(FIRST, new Vec(0,0,3), wing(4));
        index.put(SECOND, ZERO, wing(4));
        assertEquals(SECOND, index.first(RAY, 10).orElseThrow().entity());
        index.put(SECOND, ZERO, wing(9));
        assertEquals(FIRST, index.first(RAY, 10).orElseThrow().entity());
    }

    @Test void topologyChanges() {
        double[] positions = {10,-1,4,12,-1,4,11,2,4, 10,-1,6,12,-1,6,11,2,6};
        var tree = Bvh.build(new Surface(positions, new int[]{0,1,2}));
        assertEquals(4, tree.first(RAY, 9).orElseThrow().distance());
        tree.refit(new Surface(positions, new int[]{3,4,5}));
        assertEquals(6, tree.first(RAY, 9).orElseThrow().distance());
        tree.refit(new Surface(positions, new int[0]));
        assertTrue(tree.first(RAY, 9).isEmpty());
        tree.refit(wing(2));
        assertEquals(2, tree.first(RAY, 9).orElseThrow().distance());
    }

    @Test void wallBeforeWing() {
        var index = new SurfaceIndex();
        index.put(FIRST, ZERO, wing(6));
        assertTrue(index.first(RAY, 5).isEmpty());
        assertTrue(index.first(RAY, 6).isEmpty());
    }

    @Test void equalDistanceUsesFirstFace() {
        int[] faces = new int[96];
        for (int i=0; i<faces.length; i++) faces[i]=i%3;
        var tree = Bvh.build(new Surface(wing(4).xyz(), faces));
        assertEquals(0, tree.first(RAY, 9).orElseThrow().face());
    }
}
