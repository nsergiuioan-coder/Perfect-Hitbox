package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PoseStoreTest {
    private final UUID animal = UUID.randomUUID();
    private final PoseKey key = new PoseKey(1, animal, 3, 5);
    private final Surface large = scaled(3), small = scaled(1);
    private final PoseStore store = new PoseStore();

    private static Surface scaled(double size) {
        return new Surface(new double[]{0,0,0, size,0,0, 0,size,0}, new int[]{0,1,2});
    }

    @Test void otherEntityIsolated() {
        var second = new PoseKey(1, UUID.randomUUID(), 3, 5);
        store.put(key, large);
        assertTrue(store.current(second).isEmpty());
        store.put(second, small);
        assertSame(large, store.current(key).orElseThrow());
        assertSame(small, store.current(second).orElseThrow());
        store.remove(animal);
        assertTrue(store.current(key).isEmpty());
        assertSame(small, store.current(second).orElseThrow());
    }

    @Test void previousFrameIsStale() {
        store.put(key, large);
        var next = new PoseKey(1, animal, 4, 5);
        store.advance(4);
        assertTrue(store.current(next).isEmpty());
        assertSame(large, store.current(key).orElseThrow());
        store.put(next, small);
        store.advance(5);
        store.put(key, large); // late completion must not roll the clock back
        assertTrue(store.current(key).isEmpty());
        assertSame(small, store.current(next).orElseThrow());
        store.advance(7);
        assertTrue(store.current(next).isEmpty());
    }

    @Test void teleportInvalidates() {
        store.put(key, large);
        var next = new PoseKey(1, animal, 4, 5);
        store.put(next, small);
        store.remove(animal);
        assertTrue(store.current(key).isEmpty());
        assertTrue(store.current(next).isEmpty());
    }

    @Test void reloadInvalidates() {
        store.put(key, large);
        var reload = new PoseKey(1, animal, 3, 6);
        assertTrue(store.current(reload).isEmpty());
        store.clear();
        store.put(reload, small);
        assertTrue(store.current(key).isEmpty());
        assertSame(small, store.current(reload).orElseThrow());
    }

    @Test void newWorldSameId() {
        store.put(key, large);
        var otherWorld = new PoseKey(2, animal, 3, 5);
        assertTrue(store.current(otherWorld).isEmpty());
        store.clear();
        assertTrue(store.current(key).isEmpty());
        store.put(otherWorld, small);
        assertSame(small, store.current(otherWorld).orElseThrow());
    }

    @Test void overBudgetDoesNotExposePartialOrSupersededGeometry() {
        PoseStore tiny = new PoseStore(1, 84);
        tiny.put(key, small);
        var second = new PoseKey(1, UUID.randomUUID(), 3, 5);
        tiny.put(second, large);
        assertTrue(tiny.current(second).isEmpty());
        assertSame(small, tiny.current(key).orElseThrow());
        tiny.put(key, new Surface(new double[12], new int[]{0,1,2}));
        assertTrue(tiny.current(key).isEmpty());
    }
}
