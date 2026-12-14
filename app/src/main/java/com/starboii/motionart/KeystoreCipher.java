package com.starboii.motionart;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** AES-256-GCM with a single non-exportable Android Keystore key. */
final class KeystoreCipher implements ArtworkCipher {

    private static final String ALIAS = "motionart_artwork_v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    @Override
    public byte[] encrypt(byte[] plaintext, byte[] aad) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, secretKey());
        if (aad != null && aad.length > 0) cipher.updateAAD(aad);
        byte[] iv = cipher.getIV();
        if (iv == null || iv.length != IV_BYTES) {
            // decrypt() assumes the standard 12-byte GCM nonce; fail loudly
            // here rather than write entries nothing can read back.
            throw new GeneralSecurityException(
                    "unexpected GCM IV length: " + (iv == null ? -1 : iv.length));
        }
        byte[] ciphertext = cipher.doFinal(plaintext);
        byte[] out = new byte[iv.length + ciphertext.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ciphertext, 0, out, iv.length, ciphertext.length);
        return out;
    }

    @Override
    public byte[] decrypt(byte[] nonceAndCiphertext, byte[] aad)
            throws GeneralSecurityException {
        if (nonceAndCiphertext == null || nonceAndCiphertext.length <= IV_BYTES) {
            throw new GeneralSecurityException("ciphertext too short");
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, secretKey(),
                new GCMParameterSpec(TAG_BITS,
                        Arrays.copyOfRange(nonceAndCiphertext, 0, IV_BYTES)));
        if (aad != null && aad.length > 0) cipher.updateAAD(aad);
        return cipher.doFinal(nonceAndCiphertext, IV_BYTES,
                nonceAndCiphertext.length - IV_BYTES);
    }

    private SecretKey secretKey() throws GeneralSecurityException {
        SecretKey existing = loadExisting();
        if (existing != null) return existing;
        synchronized (KeystoreCipher.class) {
            // Another thread may have created the key while we waited.
            existing = loadExisting();
            if (existing != null) return existing;
            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build());
            return generator.generateKey();
        }
    }

    private SecretKey loadExisting() throws GeneralSecurityException {
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            return (SecretKey) keyStore.getKey(ALIAS, null);
        } catch (GeneralSecurityException e) {
            throw e;
        } catch (Exception e) {
            throw new GeneralSecurityException("keystore load failed", e);
        }
    }
}
