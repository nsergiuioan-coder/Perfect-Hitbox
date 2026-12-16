package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class AssemblerTest {
    private static Assembler abc() {
        var stream = new Assembler(Assembler.Mode.QUADS);
        stream.accept(0, 0, 0);
        stream.accept(1, 0, 0);
        stream.accept(1, 1, 0);
        return stream;
    }

    @Test void quadHasTwoFaces() {
        var stream = abc();
        stream.accept(0, 1, 0);
        assertArrayEquals(new int[]{0, 1, 2, 0, 2, 3}, stream.finish().indices());
    }

    @Test void abcCHasOneFace() {
        var stream = abc();
        stream.accept(1, 1, 0);
        assertArrayEquals(new int[]{0, 1, 2}, stream.finish().indices());
    }

    @Test void partialPrimitiveRejected() {
        var stream = abc();
        stream.accept(0, 1, 0);
        stream.accept(10, 0, 0);
        assertThrows(IllegalStateException.class, stream::finish);
    }

    @Test void collinearAndNonFinite() {
        var stream = new Assembler(Assembler.Mode.TRIANGLES);
        stream.accept(0, 0, 0);
        stream.accept(1, 1, 1);
        stream.accept(2, 2, 2);
        assertEquals(0, stream.finish().faceCount());
        assertThrows(IllegalArgumentException.class, () -> stream.accept(0, Double.NaN, 0));
    }

    @Test void partialPassInvalidatesEntireSurface() {
        var complete = abc();
        complete.accept(1, 1, 0);
        var truncated = abc();
        var streams = java.util.List.of(complete, truncated);
        assertThrows(IllegalStateException.class, () -> Assembler.finish(streams));
        truncated.accept(0, 1, 0);
        assertArrayEquals(new int[]{0, 1, 2, 4, 5, 6, 4, 6, 7}, Assembler.finish(streams).indices());
    }

    @Test void unknownCutoutLayerIsAmbiguous() {
        assertEquals(RenderPass.AMBIGUOUS,
                RenderPass.classify("entity_cutout_no_cull", RenderPass.AMBIGUOUS));
    }

    @Test void noBeamOrHeldItem() throws IOException {
        for (String line : Files.readAllLines(Path.of("../lab/fixture/passes.csv"))) {
            var fields = line.split(",");
            assertEquals(fields[2], RenderPass.classify(fields[0], RenderPass.valueOf(fields[1])).name(), line);
        }
    }
}
