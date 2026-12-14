package com.starboii.motionart;

import java.security.GeneralSecurityException;

/**
 * Authenticated encryption for cached artwork.
 *
 * encrypt returns nonce||ciphertext (nonce is 12 bytes for GCM). The AAD
 * binds a ciphertext to its context (track key + format); decrypting with
 * different AAD fails authentication.
 */
interface ArtworkCipher {

    byte[] encrypt(byte[] plaintext, byte[] aad) throws GeneralSecurityException;

    byte[] decrypt(byte[] nonceAndCiphertext, byte[] aad) throws GeneralSecurityException;
}
