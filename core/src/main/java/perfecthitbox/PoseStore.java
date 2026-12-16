package perfecthitbox;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Render-thread only. Each slot holds at most one complete surface per UUID. */
public final class PoseStore {
    private static final class Slot {
        final Map<UUID, Entry> entries = new HashMap<>();
        long bytes;

        void clear() {
            entries.clear();
            bytes = 0;
        }

        void remove(UUID id) {
            var removed = entries.remove(id);
            if (removed != null) bytes -= removed.bytes();
        }
    }

    private record Entry(PoseKey key, Surface mesh) {
        long bytes() {
            return 8L * mesh.xyz().length + 4L * mesh.indices().length;
        }
    }

    private final int entityLimit;
    private final long byteLimit;
    private Slot current = new Slot(), previous = new Slot();
    private long frame = Long.MIN_VALUE;

    public PoseStore() { this(512, 64L << 20); }

    PoseStore(int entityLimit, long byteLimit) {
        this.entityLimit = entityLimit;
        this.byteLimit = byteLimit;
    }

    public void advance(long next) {
        if (next <= frame) return;
        Slot spare = previous;
        previous = current;
        current = spare;
        current.clear();
        if (next != frame + 1) previous.clear();
        frame = next;
    }

    /** Takes ownership of immutable completed geometry from Assembler. */
    public void put(PoseKey key, Surface mesh) {
        advance(key.frame());
        if (key.frame() != frame) return;
        current.remove(key.entity());
        var entry = new Entry(key, mesh);
        if (current.entries.size() >= entityLimit || entry.bytes() > byteLimit - current.bytes) return;
        current.entries.put(key.entity(), entry);
        current.bytes += entry.bytes();
    }

    /** Exact keys only, including for explicitly requested historical controls. */
    public Optional<Surface> current(PoseKey key) {
        var slot = frame == key.frame() ? current : previous;
        var entry = slot.entries.get(key.entity());
        return entry != null && entry.key().equals(key) ? Optional.of(entry.mesh()) : Optional.empty();
    }

    public void remove(UUID entity) {
        current.remove(entity);
        previous.remove(entity);
    }

    public void clear() {
        current.clear();
        previous.clear();
        frame = Long.MIN_VALUE;
    }
}
