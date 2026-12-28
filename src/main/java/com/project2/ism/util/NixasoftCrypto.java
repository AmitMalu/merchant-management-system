package com.project2.ism.util;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * The encryption Nixasoft (NIXAFIN) uses: AES-256-GCM with a Base64 key.
 *
 * Their payload is Base64(IV 12 bytes + TAG 16 bytes + ciphertext). Java puts the tag AFTER the ciphertext, so the
 * two are swapped here in both directions.
 *
 * Error messages never contain the key or the data.
 */
public final class NixasoftCrypto {

    private static final int IV_BYTES = 12;
    private static final int TAG_BYTES = 16;
    private static final int KEY_BYTES = 32;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final SecureRandom RANDOM = new SecureRandom();

    private NixasoftCrypto() {
    }

    public static String encrypt(String plaintext, String base64Key) {
        SecretKeySpec key = key(base64Key);
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BYTES * 8, iv));
            byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));   // ciphertext + tag

            int length = sealed.length - TAG_BYTES;
            byte[] out = new byte[IV_BYTES + sealed.length];
            System.arraycopy(iv, 0, out, 0, IV_BYTES);
            System.arraycopy(sealed, length, out, IV_BYTES, TAG_BYTES);
            System.arraycopy(sealed, 0, out, IV_BYTES + TAG_BYTES, length);
            return Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Nixasoft encryption failed", e);
        }
    }

    /** @throws IllegalArgumentException when the text is not a payload of this kind, or was made with another key */
    public static String decrypt(String payload, String base64Key) {
        SecretKeySpec key = key(base64Key);
        byte[] in;
        try {
            in = Base64.getDecoder().decode(payload.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Nixasoft data is not Base64");
        }
        if (in.length < IV_BYTES + TAG_BYTES) {
            throw new IllegalArgumentException("Nixasoft data is too short");
        }
        int length = in.length - IV_BYTES - TAG_BYTES;
        byte[] sealed = new byte[length + TAG_BYTES];
        System.arraycopy(in, IV_BYTES + TAG_BYTES, sealed, 0, length);
        System.arraycopy(in, IV_BYTES, sealed, length, TAG_BYTES);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BYTES * 8, in, 0, IV_BYTES));
            return new String(cipher.doFinal(sealed), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Nixasoft data could not be decrypted");
        }
    }

    private static SecretKeySpec key(String base64Key) {
        byte[] bytes;
        try {
            bytes = base64Key == null ? new byte[0] : Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The Nixasoft encryption key is not valid Base64");
        }
        if (bytes.length != KEY_BYTES) {
            throw new IllegalArgumentException("The Nixasoft encryption key must be 32 bytes (Base64)");
        }
        return new SecretKeySpec(bytes, "AES");
    }
}
