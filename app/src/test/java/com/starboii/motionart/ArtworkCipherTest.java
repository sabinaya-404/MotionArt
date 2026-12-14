package com.starboii.motionart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import org.junit.Test;

/** Tests the cipher contract using plain JCE AES-GCM on the host JVM. */
public class ArtworkCipherTest {

    /** Host-side twin of KeystoreCipher: same wire contract, raw key. */
    static final class JceCipher implements ArtworkCipher {
        private final SecretKey key;

        JceCipher() throws Exception {
            KeyGenerator gen = KeyGenerator.getInstance("AES");
            gen.init(256);
            this.key = gen.generateKey();
        }

        @Override
        public byte[] encrypt(byte[] plaintext, byte[] aad) throws GeneralSecurityException {
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key);
                if (aad != null && aad.length > 0) cipher.updateAAD(aad);
                byte[] iv = cipher.getIV();
                byte[] body = cipher.doFinal(plaintext);
                byte[] out = new byte[iv.length + body.length];
                System.arraycopy(iv, 0, out, 0, iv.length);
                System.arraycopy(body, 0, out, iv.length, body.length);
                return out;
            } catch (GeneralSecurityException e) {
                throw e;
            } catch (Exception e) {
                throw new GeneralSecurityException(e);
            }
        }

        @Override
        public byte[] decrypt(byte[] nonceAndCiphertext, byte[] aad)
                throws GeneralSecurityException {
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, key,
                        new GCMParameterSpec(128, Arrays.copyOf(nonceAndCiphertext, 12)));
                if (aad != null && aad.length > 0) cipher.updateAAD(aad);
                return cipher.doFinal(nonceAndCiphertext, 12, nonceAndCiphertext.length - 12);
            } catch (GeneralSecurityException e) {
                throw e;
            } catch (Exception e) {
                throw new GeneralSecurityException(e);
            }
        }
    }

    private static final byte[] AAD = "track-a|image/gif".getBytes(StandardCharsets.UTF_8);

    @Test
    public void roundTripRestoresPlaintext() throws Exception {
        ArtworkCipher cipher = new JceCipher();
        byte[] plain = "GIF89a synthetic test payload".getBytes(StandardCharsets.US_ASCII);
        byte[] encrypted = cipher.encrypt(plain, AAD);
        assertArrayEquals(plain, cipher.decrypt(encrypted, AAD));
    }

    @Test
    public void wrongAadFailsAuthentication() throws Exception {
        ArtworkCipher cipher = new JceCipher();
        byte[] encrypted = cipher.encrypt(new byte[]{1, 2, 3}, AAD);
        byte[] otherAad = "track-b|image/gif".getBytes(StandardCharsets.UTF_8);
        assertThrows(GeneralSecurityException.class, () -> cipher.decrypt(encrypted, otherAad));
    }

    @Test
    public void tamperedCiphertextFailsAuthentication() throws Exception {
        ArtworkCipher cipher = new JceCipher();
        byte[] encrypted = cipher.encrypt(new byte[]{1, 2, 3, 4}, AAD);
        encrypted[encrypted.length - 1] ^= 0x01;
        assertThrows(GeneralSecurityException.class, () -> cipher.decrypt(encrypted, AAD));
    }

    @Test
    public void samePlaintextEncryptsDifferentlyEachTime() throws Exception {
        ArtworkCipher cipher = new JceCipher();
        byte[] plain = new byte[]{9, 9, 9};
        byte[] a = cipher.encrypt(plain, AAD);
        byte[] b = cipher.encrypt(plain, AAD);
        assertTrueNotEqual(a, b);
        assertArrayEquals(plain, cipher.decrypt(a, AAD));
        assertArrayEquals(plain, cipher.decrypt(b, AAD));
    }

    private static void assertTrueNotEqual(byte[] a, byte[] b) {
        if (Arrays.equals(a, b)) {
            throw new AssertionError("ciphertexts should differ (random nonce)");
        }
    }
}
