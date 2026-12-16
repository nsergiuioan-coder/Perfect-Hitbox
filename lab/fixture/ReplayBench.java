import java.io.*;
import java.nio.file.*;
import java.util.*;
import perfecthitbox.*;

/** Offline paired replay. Input files are expanded triangles, without pass boundaries. */
class ReplayBench {
    static final Vec ZERO = new Vec(0,0,0);

    record Pose(String name, double[] xyz, Ray ordinary) {
        Surface assemble(Assembler.Batch batch) {
            // Recover the duplicate fourth vertex on the recorded boss. For controls
            // whose original quads cannot be recovered, feed expanded triangles.
            boolean dup = xyz.length == 9*10328;
            var stream = batch.open(dup ? Assembler.Mode.QUADS : Assembler.Mode.TRIANGLES);
            for (int i=0; i<xyz.length; i+=3) {
                stream.accept(xyz[i],xyz[i+1],xyz[i+2]);
                if (dup && i%9==6) stream.accept(xyz[i],xyz[i+1],xyz[i+2]);
            }
            return batch.finish();
        }
    }

    static class Search {
        Bvh tree;
        SurfaceIndex.Target scan;
        final boolean bvh;
        Search(boolean bvh) { this.bvh = bvh; }
        void update(Surface mesh) {
            if (!bvh) scan = new SurfaceIndex.Target(ZERO, mesh);
            else if (tree == null) tree = Bvh.build(mesh);
            else tree.refit(mesh);
        }
        Optional<Hit> first(Ray ray, double wall) {
            return bvh ? tree.first(ray, wall) : scan.first(ray, wall);
        }
    }

    static void run(List<Pose> poses, boolean extended, long seed, PrintWriter out) {
        Random random = new Random(seed);
        Assembler.Layout hint = null;
        var direct = new Search(false);
        var bvh = new Search(true);
        var cpu = (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        for (int round=-24; round<64; round++) {
            // Include the first build after warmup and all subsequent refits.
            if (round == 0) {
                direct = new Search(false);
                bvh = new Search(true);
            }
            for (var pose : poses) {
                Ray ray = pose.ordinary;
                if (extended) {
                    var eye = ray.origin();
                    double x=random.nextGaussian()*12-eye.x(), y=random.nextGaussian()*6+6-eye.y();
                    double z=random.nextGaussian()*12-eye.z();
                    double n=Math.sqrt(x*x+y*y+z*z);
                    ray = new Ray(eye,new Vec(x/n,y/n,z/n),64);
                }
                double wall = extended && round%4==0 ? random.nextDouble()*64 : Double.POSITIVE_INFINITY;
                long bytes = cpu.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                var batch = new Assembler.Batch(hint);
                Surface mesh = pose.assemble(batch);
                hint = batch.layout();
                long assembly = System.nanoTime()-start;
                bytes = cpu.getCurrentThreadAllocatedBytes()-bytes;
                if (round == -24) {
                    if (mesh.indices().length * 3 != pose.xyz.length) throw new AssertionError("Lost faces");
                    for (int i=0; i<pose.xyz.length; i++)
                        if (mesh.xyz()[3*mesh.indices()[i/3]+i%3] != pose.xyz[i]) throw new AssertionError("Changed");
                }
                Optional<Hit> expected = Direct.first(ray,mesh,wall);
                for (int i=0; i<2; i++) {
                    Search search = (round+i)%2==0 ? direct : bvh;
                    long extra = cpu.getCurrentThreadAllocatedBytes();
                    long begin = System.nanoTime();
                    search.update(mesh);
                    long mid = System.nanoTime();
                    var actual = search.first(ray,wall);
                    long end = System.nanoTime();
                    extra = cpu.getCurrentThreadAllocatedBytes()-extra;
                    if (!expected.equals(actual)) throw new AssertionError(pose.name + " " + ray);
                    if (round>=0)
                        out.println(pose.name+","+extended+","+round+","+(search.bvh?"bvh":"direct")+","+
                                assembly+","+(mid-begin)+","+(end-mid)+","+bytes+","+extra+","+actual.isPresent());
                }
            }
        }
    }

    public static void main(String[] args) throws IOException {
        var groups = new LinkedHashMap<String,List<Pose>>();
        for (String line : Files.readAllLines(Path.of(args[0]))) {
            String[] fields = line.split(",");
            Path path = Path.of(fields[1]);
            if (Files.size(path)==0 || Files.size(path)%72!=0) throw new IOException("Incomplete mesh");
            double[] p = new double[Math.toIntExact(Files.size(path)/8)];
            try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
                for (int i=0; i<p.length; i++) p[i]=in.readDouble();
            }
            double[] v = Arrays.stream(fields,2,9).mapToDouble(Double::parseDouble).toArray();
            Ray ray = new Ray(new Vec(v[0],v[1],v[2]),new Vec(v[3],v[4],v[5]),v[6]);
            groups.computeIfAbsent(fields[0], k -> new ArrayList<>()).add(
                    new Pose(path.getFileName().toString(),p,ray));
        }
        try (var out = new PrintWriter(Files.newBufferedWriter(Path.of(args[1])))) {
            out.println("mesh,extended,round,search,assemble_ns,update_ns,query_ns,assemble_bytes,search_bytes,hit");
            for (var group : groups.entrySet()) {
                run(group.getValue(),false,Long.parseLong(args[2]),out);
                if (group.getKey().equals("boss")) run(group.getValue(),true,Long.parseLong(args[2]),out);
            }
        }
    }
}
