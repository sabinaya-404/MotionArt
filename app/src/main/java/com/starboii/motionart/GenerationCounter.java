package com.starboii.motionart;

/** Monotonic payload generation source, persisted through a Store. */
final class GenerationCounter {

    interface Store {
        long get();
        void put(long value);
    }

    private final Store store;

    GenerationCounter(Store store) {
        this.store = store;
    }

    synchronized long next() {
        long next = store.get() + 1;
        store.put(next);
        return next;
    }
}
