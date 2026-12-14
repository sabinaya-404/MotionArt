package com.starboii.motionart;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Test;

public class SyntheticAssetTest {

    @Test
    public void syntheticGifHasGif89aHeaderAndLoopExtension() throws Exception {
        Path gif = Path.of("src/main/res/raw/synthetic_animation.gif");
        if (!Files.exists(gif)) {
            // Unit tests may run with the module dir or repo root as working dir.
            gif = Path.of("app/src/main/res/raw/synthetic_animation.gif");
        }
        if (!Files.exists(gif)) {
            fail("synthetic_animation.gif not found from working dir "
                    + Path.of("").toAbsolutePath());
        }
        byte[] bytes = Files.readAllBytes(gif);
        String head = new String(bytes, 0, Math.min(bytes.length, 1024), StandardCharsets.ISO_8859_1);
        assertTrue(head.startsWith("GIF89a"));
        assertTrue(head.contains("NETSCAPE2.0"));
        assertTrue(bytes[bytes.length - 1] == 0x3B); // GIF trailer
    }
}
