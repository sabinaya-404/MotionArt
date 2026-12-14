package com.starboii.motionart;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TransportSelectorTest {

    @Test
    public void smallPayloadsStayOnBinder() {
        assertFalse(TransportSelector.useSharedMemory(0));
        assertFalse(TransportSelector.useSharedMemory(PayloadEnvelope.MAX_PAYLOAD_BYTES));
    }

    @Test
    public void largePayloadsUseSharedMemory() {
        assertTrue(TransportSelector.useSharedMemory(PayloadEnvelope.MAX_PAYLOAD_BYTES + 1));
        assertTrue(TransportSelector.useSharedMemory(4 * 1024 * 1024));
    }
}
