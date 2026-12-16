package com.intelliatech.app.security.banking;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BankDataCipherTest {
    private static final BankDataCipher.Context FIELD = context(22, "record_1", "accountNumber");

    @Test
    void receiptSnapshotCannotReturnAFullAccountNumber() {
        assertEquals("XXXX 0099", BankIdentifierMask.receiptAccount("000123450099"));
        assertEquals("XXXX 0099", BankIdentifierMask.receiptAccount("**** **** 0099"));
        assertEquals("XXXX 0099", BankIdentifierMask.receiptAccount("XXXX 0099"));
        assertEquals("XXXX", BankIdentifierMask.receiptAccount("0099"));
        assertEquals("XXXX", BankIdentifierMask.receiptAccount("unexpected value"));
    }

    @Test
    void encryptsWithRandomNoncesAndPreservesLeadingZeroes() {
        var cipher = cipher("v1", (byte) 4);
        String first = cipher.encrypt("000123456789", FIELD);
        String second = cipher.encrypt("000123456789", FIELD);
        assertNotEquals(first, second);
        assertEquals("000123456789", cipher.decrypt(first, FIELD));
        assertEquals("000123456789", cipher.decrypt(second, FIELD));
        assertNull(cipher.encrypt(null, FIELD));
        assertNull(cipher.decrypt(null, FIELD));
    }

    @Test
    void rejectsPlaintextTamperingWrongKeyAndContextSwaps() {
        var cipher = cipher("v1", (byte) 4);
        String stored = cipher.encrypt("123456789", FIELD);
        String[] parts = stored.split(":", -1);
        byte[] ciphertext = Base64.getUrlDecoder().decode(parts[4]);
        ciphertext[0] ^= 1;
        parts[4] = Base64.getUrlEncoder().withoutPadding().encodeToString(ciphertext);
        assertThrows(BankDataCipher.ProtectionException.class, () -> cipher.decrypt(String.join(":", parts), FIELD));
        assertThrows(BankDataCipher.ProtectionException.class, () -> cipher.decrypt("123456789", FIELD));
        assertThrows(BankDataCipher.ProtectionException.class, () -> cipher.encrypt(stored, FIELD));
        assertThrows(BankDataCipher.ProtectionException.class, () -> cipher("v1", (byte) 9).decrypt(stored, FIELD));
        for (var other : new BankDataCipher.Context[] {
                context(23, "record_1", "accountNumber"),
                context(22, "record_2", "accountNumber"),
                context(22, "record_1", "holderName"),
                new BankDataCipher.Context(22, "vendor", "record_1", "accountNumber")
        }) {
            assertThrows(BankDataCipher.ProtectionException.class, () -> cipher.decrypt(stored, other));
        }
    }

    @Test
    void rotatesUsingTheActiveVersionAndStillReadsThePreviousVersion() {
        String old = cipher("v1", (byte) 4).encrypt("bank data", FIELD);
        var cipher = cipher("v2", (byte) 4);
        String rotated = cipher.rotate(old, FIELD);
        assertTrue(rotated.startsWith("BANK1:v2:"));
        assertEquals("bank data", cipher.decrypt(old, FIELD));
        assertEquals("bank data", cipher.decrypt(rotated, FIELD));
    }

    private static BankDataCipher.Context context(long org, String id, String field) {
        return new BankDataCipher.Context(org, "bank-account", id, field);
    }

    /** Deterministic test fixture, deliberately not available as an application key provider. */
    private static BankDataCipher cipher(String active, byte seed) {
        return new BankDataCipher(new BankDataKeyProvider() {
            private byte[] key(String version) {
                byte[] bytes = new byte[32];
                bytes[0] = seed;
                bytes[1] = (byte) version.charAt(1);
                return bytes;
            }
            public DataKey generate(BankDataCipher.Context context) {
                return new DataKey(active, key(active), new byte[] { 1 });
            }
            public byte[] unwrap(String version, byte[] wrapped, BankDataCipher.Context context) {
                return key(version);
            }
        });
    }
}
