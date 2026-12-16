package perfecthitbox;

import java.util.*;

/** Render-thread only. A balanced centroid split with reusable leaves and internal boxes. */
public final class Bvh {
    private static final int LEAF = 12;
    private static final class Node {
        final Bounds box = new Bounds();
        final int from, to;
        Node left, right;
        Node(int from, int to) { this.from=from; this.to=to; }
    }

    private Surface surface;
    private int[] order;
    private Node root;
    private double best;
    private int face;

    private Bvh() {}

    public static Bvh build(Surface mesh) {
        Bvh tree = new Bvh();
        tree.refit(mesh);
        return tree;
    }

    /** Mesh buffers follow Surface's read-only ownership contract. */
    public void refit(Surface mesh) {
        boolean changed = surface == null || !Arrays.equals(mesh.indices(), surface.indices());
        surface = mesh;
        if (changed) {
            var sorted = new Integer[mesh.faceCount()];
            Arrays.setAll(sorted, i -> i);
            order = new int[sorted.length];
            root = split(sorted, 0, sorted.length);
        } else update(root);
    }

    private double center(int f, int axis) {
        var p = surface.xyz();
        var i = surface.indices();
        return p[3*i[3*f]+axis] + p[3*i[3*f+1]+axis] + p[3*i[3*f+2]+axis];
    }

    private Node split(Integer[] sorted, int from, int to) {
        var node = new Node(from, to);
        for (int i=from; i<to; i++) order[i]=sorted[i];
        fit(node);
        if (to-from > LEAF) {
            int axis = node.box.longestAxis();
            Arrays.sort(sorted, from, to, Comparator.comparingDouble(f -> center(f,axis)));
            int mid = (from+to) >>> 1;
            node.left = split(sorted, from, mid);
            node.right = split(sorted, mid, to);
        }
        return node;
    }

    private void update(Node node) {
        if (node.left == null) fit(node);
        else {
            update(node.left);
            update(node.right);
            node.box.union(node.left.box, node.right.box);
        }
    }

    private void fit(Node node) {
        node.box.reset();
        for (int i=node.from; i<node.to; i++) {
            int f=3*order[i];
            for (int j=f; j<f+3; j++) node.box.include(surface.xyz(), 3*surface.indices()[j]);
        }
    }

    public Optional<Hit> first(Ray ray, double wallDistance) {
        best = Direct.exclusiveWallLimit(wallDistance);
        face = -1;
        if (Double.isFinite(root.box.near(ray, best))) visit(root, ray);
        return face < 0 ? Optional.empty() : Optional.of(new Hit(face,best));
    }

    private void visit(Node node, Ray ray) {
        if (node.left == null) {
            for (int i=node.from; i<node.to; i++) {
                int f = order[i];
                double t = Direct.distance(ray, surface, f);
                if (t >= 0 && t <= ray.reach() && (t < best || t == best && f < face)) {
                    face = f;
                    best = t;
                }
            }
            return;
        }
        double a = node.left.box.near(ray,best), b = node.right.box.near(ray,best);
        if (Double.isFinite(Math.min(a,b))) visit(a<=b ? node.left : node.right, ray);
        if (Double.isFinite(Math.max(a,b)) && Math.max(a,b)<=best)
            visit(a<=b ? node.right : node.left, ray);
    }
}
