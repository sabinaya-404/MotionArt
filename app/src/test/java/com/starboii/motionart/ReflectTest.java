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
