package com.starboii.motionart;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class GenerationCounterTest {

    private static final class MemoryStore implements GenerationCounter.Store {
        long value;

        @Override
        public long get() {
            return value;
        }

        @Override
        public void put(long v) {
            value = v;
        }
    }

    @Test
    public void incrementsMonotonicallyFromZero() {
        GenerationCounter counter = new GenerationCounter(new MemoryStore());
        assertEquals(1, counter.next());
        assertEquals(2, counter.next());
        assertEquals(3, counter.next());
    }

    @Test
    public void continuesAfterRestartWithSameStore() {
        MemoryStore store = new MemoryStore();
        store.put(41);
        GenerationCounter counter = new GenerationCounter(store);
        assertEquals(42, counter.next());
    }
}
