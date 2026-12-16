package com.intelliatech.app.security.banking;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Explicit field encryption. Callers must authorize and resolve the record
 * before constructing its context; this class is not an authorization layer.
 */
public final class BankDataCipher {
    private static final String PREFIX = "BANK1";
    private static final int NONCE_LENGTH = 12;
    private static final int TAG_LENGTH = 16;
    private static final int MAX_VALUE_BYTES = 16_384;
    private static final int MAX_ENVELOPE_LENGTH = 32_768;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final BankDataKeyProvider keys;

    public BankDataCipher(BankDataKeyProvider keys) {
        this.keys = Objects.requireNonNull(keys);
    }

    public record Context(long organizationId, String entity, String recordId, String field) {
        public Context {
            if (organizationId <= 0 || !identifier(entity) || !identifier(recordId) || !identifier(field)) {
                throw new IllegalArgumentException("Invalid banking encryption context.");
            }
        }

        private byte[] aad(String keyVersion) {
            return String.join("\u0000", "iral", PREFIX, keyVersion, Long.toString(organizationId), entity, recordId, field)
                    .getBytes(StandardCharsets.UTF_8);
        }
    }

    public String encrypt(String plaintext, Context context) {
        Objects.requireNonNull(context);
        if (plaintext == null) return null;
        if (plaintext.startsWith(PREFIX + ":")) throw new ProtectionException();
        byte[] input = plaintext.getBytes(StandardCharsets.UTF_8);
        try (var key = keys.generate(context)) {
            if (input.length > MAX_VALUE_BYTES || !identifier(key.version()) || key.raw().length != 32) throw new ProtectionException();
            byte[] nonce = new byte[NONCE_LENGTH];
            RANDOM.nextBytes(nonce);
            byte[] output = transform(Cipher.ENCRYPT_MODE, key.raw(), nonce, input, context.aad(key.version()));
            String wrapped = encode(key.wrapped());
            String envelope = String.join(":", PREFIX, key.version(), wrapped, encode(nonce), encode(output));
            if (envelope.length() > MAX_ENVELOPE_LENGTH) throw new ProtectionException();
            return envelope;
        } catch (GeneralSecurityException | RuntimeException ex) {
            throw new ProtectionException();
        } finally {
            Arrays.fill(input, (byte) 0);
        }
    }

    public String decrypt(String stored, Context context) {
        Objects.requireNonNull(context);
        if (stored == null) return null;
        byte[] raw = null;
        byte[] plaintext = null;
        try {
            if (stored.length() > MAX_ENVELOPE_LENGTH) throw new ProtectionException();
            String[] parts = stored.split(":", -1);
            if (parts.length != 5 || !PREFIX.equals(parts[0]) || !identifier(parts[1])) throw new ProtectionException();
            byte[] nonce = decode(parts[3]);
            byte[] encrypted = decode(parts[4]);
            if (nonce.length != NONCE_LENGTH || encrypted.length < TAG_LENGTH || encrypted.length > MAX_VALUE_BYTES + TAG_LENGTH)
                throw new ProtectionException();
            raw = keys.unwrap(parts[1], decode(parts[2]), context);
            if (raw.length != 32) throw new ProtectionException();
            plaintext = transform(Cipher.DECRYPT_MODE, raw, nonce, encrypted, context.aad(parts[1]));
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | RuntimeException ex) {
            throw new ProtectionException();
        } finally {
            if (raw != null) Arrays.fill(raw, (byte) 0);
            if (plaintext != null) Arrays.fill(plaintext, (byte) 0);
        }
    }

    public String rotate(String stored, Context context) {
        return encrypt(decrypt(stored, context), context);
    }

    private static byte[] transform(int mode, byte[] key, byte[] nonce, byte[] value, byte[] aad)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_LENGTH * 8, nonce));
        cipher.updateAAD(aad);
        return cipher.doFinal(value);
    }

    static boolean identifier(String value) {
        return value != null && value.matches("[A-Za-z0-9_.-]{1,128}");
    }

    private static String encode(byte[] value) { return Base64.getUrlEncoder().withoutPadding().encodeToString(value); }
    private static byte[] decode(String value) { return Base64.getUrlDecoder().decode(value); }

    public static final class ProtectionException extends IllegalStateException {
        public ProtectionException() {
            super("Unable to securely process banking details.");
        }
    }
}
