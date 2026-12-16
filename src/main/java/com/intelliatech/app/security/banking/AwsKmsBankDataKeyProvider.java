package com.intelliatech.app.security.banking;

import java.util.Map;
import java.util.Objects;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.DataKeySpec;

/** Uses a fresh envelope data key for every encrypted field. */
public final class AwsKmsBankDataKeyProvider implements BankDataKeyProvider {
    private final KmsClient kms;
    private final String activeVersion;
    private final Map<String, String> keyArns;

    public AwsKmsBankDataKeyProvider(KmsClient kms, String activeVersion, Map<String, String> keyArns) {
        this.kms = Objects.requireNonNull(kms);
        this.keyArns = Map.copyOf(keyArns);
        if (!this.keyArns.containsKey(activeVersion) || this.keyArns.entrySet().stream().anyMatch(entry ->
                !BankDataCipher.identifier(entry.getKey()) ||
                        !entry.getValue().matches("arn:aws(?:-[a-z]+)*:kms:[a-z0-9-]+:[0-9]{12}:key/[a-zA-Z0-9-]+"))) {
            throw new IllegalArgumentException("Banking encryption requires an active version and KMS key ARNs.");
        }
        this.activeVersion = activeVersion;
    }

    @Override
    public DataKey generate(BankDataCipher.Context context) {
        var response = kms.generateDataKey(request -> request.keyId(keyArns.get(activeVersion))
                .keySpec(DataKeySpec.AES_256).encryptionContext(kmsContext(context)));
        return new DataKey(activeVersion, response.plaintext().asByteArray(), response.ciphertextBlob().asByteArray());
    }

    @Override
    public byte[] unwrap(String version, byte[] wrapped, BankDataCipher.Context context) {
        String keyArn = keyArns.get(version);
        if (keyArn == null || wrapped.length == 0) throw new BankDataCipher.ProtectionException();
        return kms.decrypt(request -> request.keyId(keyArn).ciphertextBlob(SdkBytes.fromByteArray(wrapped))
                .encryptionContext(kmsContext(context))).plaintext().asByteArray();
    }

    private static Map<String, String> kmsContext(BankDataCipher.Context context) {
        // KMS logs encryption context. Keep customer data and field values out.
        return Map.of("application", "iral-banking", "organization", Long.toString(context.organizationId()));
    }
}
