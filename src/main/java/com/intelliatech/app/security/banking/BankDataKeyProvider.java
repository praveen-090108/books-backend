package com.intelliatech.app.security.banking;

import java.util.Arrays;

/** Provider implementations must return caller-owned plaintext key bytes. */
public interface BankDataKeyProvider {
    DataKey generate(BankDataCipher.Context context);
    byte[] unwrap(String version, byte[] wrapped, BankDataCipher.Context context);

    record DataKey(String version, byte[] raw, byte[] wrapped) implements AutoCloseable {
        @Override
        public void close() { Arrays.fill(raw, (byte) 0); }
    }
}
