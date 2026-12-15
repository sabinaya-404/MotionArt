package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Calendar;

import org.junit.Test;

public class HookHealthTest {

    @Test
    public void notInstalledMessage() {
        assertEquals("Hook health: not installed in SystemUI yet.",
                HookHealth.format(false, null, 0, 0, 0, false));
    }

    @Test
    public void installedWithAppliedDetails() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 8);
        cal.set(Calendar.MINUTE, 15);
        cal.set(Calendar.SECOND, 24);
        cal.set(Calendar.MILLISECOND, 0);
        String text = HookHealth.format(true, "ipc", 65, cal.getTimeInMillis(), 2, false);
        assertTrue(text.startsWith("Hook: installed"));
        assertTrue(text.contains("last applied ipc gen=65 at 08:15:24"));
        assertTrue(text.contains("failures 2"));
    }

    @Test
    public void disabledIsFlagged() {
        String text = HookHealth.format(true, "bundled", 3, 0, 20, true);
        assertTrue(text.contains("AUTO-DISABLED"));
    }

    @Test
    public void noAppliedSourceOmitsDetails() {
        String text = HookHealth.format(true, null, 0, 0, 0, false);
        assertEquals("Hook: installed · failures 0", text);
    }
}
