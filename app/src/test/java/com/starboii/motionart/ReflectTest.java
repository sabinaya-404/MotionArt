package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class ReflectTest {

    @Test
    public void findsBootstrapClass() throws Exception {
        assertEquals(String.class, Reflect.findClass("java.lang.String", null));
    }

    @Test
    public void missingClassNamesTargetAndCause() {
        try {
            Reflect.findClass("com.example.DoesNotExist", null);
            fail("expected LookupException");
        } catch (Reflect.LookupException e) {
            assertTrue(e.getMessage().contains("class com.example.DoesNotExist"));
            assertTrue(e.getCause() instanceof ClassNotFoundException);
        }
    }

    @Test
    public void findsDeclaredMethod() throws Exception {
        assertEquals("substring",
                Reflect.findMethod(String.class, "substring", int.class, int.class).getName());
    }

    private static class HolderBase {
        @SuppressWarnings("unused")
        private String label;
    }

    private static class Holder extends HolderBase {
        @SuppressWarnings("unused")
        private Integer current;
    }

    @Test
    public void findsFieldByTypeInHierarchy() throws Exception {
        assertEquals("current",
                Reflect.findFieldOfType(Holder.class, Integer.class).getName());
        assertEquals("label",
                Reflect.findFieldOfType(Holder.class, String.class).getName());
        assertEquals(null, Reflect.findFieldOfType(Holder.class, Double.class));
    }

    @Test
    public void missingMethodNamesTargetWithSignature() {
        try {
            Reflect.findMethod(String.class, "noSuchMethodXYZ", int.class, boolean.class);
            fail("expected LookupException");
        } catch (Reflect.LookupException e) {
            assertTrue(e.getMessage().contains(
                    "method java.lang.String#noSuchMethodXYZ(int, boolean)"));
            assertTrue(e.getCause() instanceof NoSuchMethodException);
        }
    }
}
