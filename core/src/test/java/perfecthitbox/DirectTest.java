package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DirectTest {
    private final Vec forward = new Vec(0,0,1);
    private final Ray ray = new Ray(new Vec(0,0,0), forward, 5);
    private final Surface mesh = new Surface(new double[]{
        -1,-1,4, 1,-1,4, 0,1,4,
        -1,-1,2, 1,-1,2, 0,1,2
    }, new int[]{0,1,2, 3,4,5});

    @Test void nearestBeforeWall() {
        assertEquals(2.0, Direct.first(ray, mesh, 5).orElseThrow().distance(), 1e-8);
        assertTrue(Direct.first(ray, mesh, 1.99).isEmpty());
        assertTrue(Direct.first(ray, mesh, 2.0).isEmpty());
    }

    @Test void obliqueWallTieRoundsDown() {
        Ray diagonal = new Ray(ray.origin(), new Vec(.6,0,.8), 5);
        Surface triangle = new Surface(new double[]{2.75,-.75,4, 3.75,-.75,4, 2.75,2.25,4},
                                       new int[]{0,1,2});
        assertTrue(Direct.first(diagonal, triangle, 5).isEmpty());
        assertEquals(5, Direct.first(diagonal, triangle, 5.000001).orElseThrow().distance(), 1e-14);
        assertEquals(5, Direct.first(diagonal, triangle, Double.POSITIVE_INFINITY)
                .orElseThrow().distance(), 1e-14);
    }

    @Test void backFace() {
        Ray reverse = new Ray(new Vec(0,0,6), new Vec(0,0,-1), 2);
        assertEquals(new Hit(0,2), Direct.first(reverse, mesh, Double.POSITIVE_INFINITY).orElseThrow());
    }

    @Test void sharedEdge() {
        Surface square = new Surface(new double[]{-1,-1,3, 1,-1,3, 1,1,3, -1,1,3},
                                     new int[]{0,1,2, 2,3,0});
        assertEquals(new Hit(0,3), Direct.first(ray, square, 4).orElseThrow());
    }

    @Test void emptyCorner() {
        Ray insideBounds = new Ray(new Vec(.9,.9,3), forward, 5);
        assertTrue(Direct.first(insideBounds, mesh, 5).isEmpty());
    }

    @Test void outsideParent() {
        Ray wingRay = new Ray(new Vec(12,0,0), forward, 5);
        Surface wing = new Surface(new double[]{11,-1,3, 13,-1,3, 12,1,3}, new int[]{0,2,1});
        assertEquals(new Hit(0,3), Direct.first(wingRay, wing, 4).orElseThrow());
    }

    @Test void beyondReach() {
        assertTrue(Direct.first(new Ray(ray.origin(), forward, 1.99), mesh, 5).isEmpty());
    }

    @Test void largeCoordinates() {
        double shift = 1_000_000;
        double[] xyz = mesh.xyz().clone();
        for (int i = 0; i < xyz.length; i++) xyz[i] += shift;
        Ray moved = new Ray(new Vec(shift,shift,shift), forward, 5);
        assertEquals(new Hit(1,2), Direct.first(moved, new Surface(xyz, mesh.indices()), 5).orElseThrow());
    }

    @Test void skipsBehindAndDegenerate() {
        Surface degenerate = new Surface(mesh.xyz(), new int[]{3,4,5, 0,0,2});
        assertTrue(Direct.first(new Ray(new Vec(0,0,3), forward, 5), degenerate, 5).isEmpty());
    }
}
