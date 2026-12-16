package com.intelliatech.app.security.banking;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.kms.KmsClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "iral.banking.crypto.enabled", havingValue = "true")
class BankDataEncryptionConfiguration {
    @Bean(destroyMethod = "close")
    KmsClient bankingKmsClient(@Value("${iral.banking.crypto.region}") String region) {
        if (region.isBlank()) throw new IllegalArgumentException("Banking encryption requires a KMS region.");
        return KmsClient.builder().region(Region.of(region)).build();
    }

    @Bean
    BankDataCipher bankDataCipher(KmsClient bankingKmsClient,
            @Value("${iral.banking.crypto.active-version}") String activeVersion,
            @Value("${iral.banking.crypto.key-arns}") String versions) {
        Map<String, String> keys = new LinkedHashMap<>();
        for (String version : versions.split(",", -1)) {
            String[] pair = version.strip().split("=", 2);
            if (pair.length != 2 || keys.putIfAbsent(pair[0].strip(), pair[1].strip()) != null)
                throw new IllegalArgumentException("Invalid banking encryption key version mapping.");
        }
        return new BankDataCipher(new AwsKmsBankDataKeyProvider(bankingKmsClient, activeVersion.strip(), keys));
    }
}
