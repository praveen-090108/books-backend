package com.intelliatech.app.service.impl;

import com.intelliatech.app.config.LocalStorageProperties;
import com.intelliatech.app.config.StorageProperties;
import com.intelliatech.app.dto.response.FileUploadResponse;
import com.intelliatech.app.service.FileStorageService;
import com.intelliatech.app.service.IntegrationSettingsService;
import com.intelliatech.app.util.S3StorageUtil;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class S3FileStorageService implements FileStorageService {

    private static final long MAX_LOGO_SIZE_BYTES = 2 * 1024 * 1024;
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/png",
            "image/jpeg",
            "image/svg+xml",
            "image/webp"
    );
    private static final long MAX_PAYMENT_ATTACHMENT_SIZE_BYTES = 10 * 1024 * 1024;
    private static final Set<String> ALLOWED_PAYMENT_ATTACHMENT_TYPES = Set.of(
            "application/pdf",
            "image/png",
            "image/jpeg"
    );
    private static final Set<String> ALLOWED_PURCHASE_ORDER_ATTACHMENT_TYPES = Set.of(
            "application/pdf",
            "image/png",
            "image/jpeg",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    );
    private static final Set<String> ALLOWED_PROJECT_DOCUMENT_TYPES = Set.of(
            "application/pdf", "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "text/csv", "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "text/plain", "image/png", "image/jpeg", "image/webp",
            "application/zip", "application/x-zip-compressed"
    );
    private static final long MAX_ASSET_IMAGE_SIZE_BYTES = 10 * 1024 * 1024;
    private static final Set<String> ALLOWED_ASSET_IMAGE_TYPES = Set.of(
            "image/png", "image/jpeg", "image/webp"
    );

    private final IntegrationSettingsService integrationSettings;
    private final StorageProperties storageProperties;
    private final LocalStorageProperties localProperties;
    private final S3StorageUtil s3StorageUtil;

    @Override
    public FileUploadResponse uploadBrandingLogo(MultipartFile file) {
        validateFile(file, MAX_LOGO_SIZE_BYTES, ALLOWED_CONTENT_TYPES,
                "Logo file is required.", "Logo file size must be 2 MB or less.",
                "Only PNG, JPG, SVG, and WEBP logo files are supported.");
        return upload(file, "branding/logo/", "logo");
    }

    @Override
    public FileUploadResponse uploadPaymentAttachment(MultipartFile file) {
        validateFile(file, MAX_PAYMENT_ATTACHMENT_SIZE_BYTES, ALLOWED_PAYMENT_ATTACHMENT_TYPES,
                "Payment attachment is required.", "Payment attachment size must be 10 MB or less.",
                "Only PDF, PNG, and JPG payment attachments are supported.");
        return upload(file, "payments/attachments/", "payment-attachment");
    }

    @Override
    public FileUploadResponse uploadPurchaseOrderAttachment(MultipartFile file) {
        validateFile(file, MAX_PAYMENT_ATTACHMENT_SIZE_BYTES, ALLOWED_PURCHASE_ORDER_ATTACHMENT_TYPES,
                "Purchase order attachment is required.", "Purchase order attachment size must be 10 MB or less.",
                "Only PDF, PNG, JPG, DOC, DOCX, XLS, and XLSX purchase order attachments are supported.");
        return upload(file, "purchase-orders/attachments/", "purchase-order-attachment");
    }

    @Override
    public FileUploadResponse uploadBillAttachment(MultipartFile file) {
        validateFile(file, MAX_PAYMENT_ATTACHMENT_SIZE_BYTES, ALLOWED_PURCHASE_ORDER_ATTACHMENT_TYPES,
                "Bill attachment is required.", "Bill attachment size must be 10 MB or less.",
                "Only PDF, PNG, JPG, DOC, DOCX, XLS, and XLSX Bill attachments are supported.");
        return upload(file, "bills/attachments/", "bill-attachment");
    }

    @Override
    public FileUploadResponse uploadLeadProfile(MultipartFile file) {
        validateFile(file, MAX_PAYMENT_ATTACHMENT_SIZE_BYTES, ALLOWED_PURCHASE_ORDER_ATTACHMENT_TYPES,
                "Candidate profile is required.", "Candidate profile size must be 10 MB or less.",
                "Only PDF, PNG, JPG, DOC, DOCX, XLS, and XLSX candidate profiles are supported.");
        return upload(file, "leads/profiles/", "candidate-profile");
    }

    @Override
    public FileUploadResponse uploadCustomerAttachment(MultipartFile file) {
        validateFile(file, MAX_PAYMENT_ATTACHMENT_SIZE_BYTES, ALLOWED_PURCHASE_ORDER_ATTACHMENT_TYPES,
                "Customer attachment is required.", "Customer attachment size must be 10 MB or less.",
                "Only PDF, PNG, JPG, DOC, DOCX, XLS, and XLSX customer attachments are supported.");
        return upload(file, "customers/attachments/", "customer-attachment");
    }

    @Override
    public FileUploadResponse uploadProjectDocument(MultipartFile file, String projectType, Long projectId) {
        validateFile(file, MAX_PAYMENT_ATTACHMENT_SIZE_BYTES, ALLOWED_PROJECT_DOCUMENT_TYPES,
                "Project document is required.", "Project document size must be 10 MB or less.",
                "Unsupported project document type.");
        String safeType = "fixedCost".equals(projectType) ? "fixed-cost" : "staffing";
        return upload(file, "projects/" + safeType + "/" + projectId + "/documents/", "project-document");
    }

    @Override
    public FileUploadResponse uploadAssetImage(MultipartFile file, Long assetId) {
        validateFile(file, MAX_ASSET_IMAGE_SIZE_BYTES, ALLOWED_ASSET_IMAGE_TYPES,
                "Asset image is required.", "Asset image size must be 10 MB or less.",
                "Only PNG, JPG, JPEG, and WEBP asset images are supported.");
        return upload(file, "assets/" + assetId + "/images/", "asset-image");
    }

    @Override
    public StoredFile download(String key) {
        if (key != null && key.contains("private/lead-submissions/")) {
            throw new IllegalArgumentException("File does not exist.");
        }
        if (!isS3Key(key) && legacyLocalFileExists(key)) {
            return downloadLegacyLocalFile(key);
        }
        String resolvedKey = isS3Key(key) ? key : normalizedPrefix() + key;
        if (StringUtils.hasText(resolvedKey)) {
            var object = s3StorageUtil.download(resolvedKey);
            return new StoredFile(object.content(), object.contentType());
        }
        throw new IllegalArgumentException("File does not exist.");
    }

    @Override
    public StoredFile downloadLeadSubmission(String key, long organizationId, long leadId) {
        String prefix = normalizedPrefix() + "private/lead-submissions/" + organizationId + "/" + leadId + "/";
        if (key == null || !key.startsWith(prefix) || !key.substring(prefix.length()).matches("[a-f0-9-]{36}\\.[a-z0-9]+")) {
            throw new IllegalArgumentException("File does not exist.");
        }
        var object = s3StorageUtil.download(key);
        return new StoredFile(object.content(), object.contentType());
    }

    @Override
    public FileUploadResponse uploadLeadSubmission(MultipartFile file, long organizationId, long leadId, boolean proposal) {
        Set<String> resumeTypes = Set.of("application/pdf", "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        Set<String> types = new java.util.HashSet<>(resumeTypes);
        if (proposal) types.addAll(Set.of("application/vnd.ms-excel", "application/vnd.ms-powerpoint",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation"));
        validateFile(file, (proposal ? 25L : 10L) * 1024 * 1024, types,
                "An attachment is required.", "Attachment exceeds the allowed size.", "Unsupported attachment type.");
        String ext = extension(file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
        String expected = switch (ext) {
            case ".pdf" -> "application/pdf";
            case ".doc" -> "application/msword";
            case ".docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case ".xls" -> "application/vnd.ms-excel";
            case ".xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case ".ppt" -> "application/vnd.ms-powerpoint";
            case ".pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            default -> "";
        };
        if (!expected.equalsIgnoreCase(file.getContentType())) throw new IllegalArgumentException("Attachment extension does not match its type.");
        byte[] signature = java.util.HexFormat.of().parseHex(switch (ext) {
            case ".pdf" -> "255044462d";
            case ".doc", ".xls", ".ppt" -> "d0cf11e0a1b11ae1";
            default -> "504b0304";
        });
        try (var stream = file.getInputStream()) {
            if (!java.util.Arrays.equals(stream.readNBytes(signature.length), signature))
                throw new IllegalArgumentException("Attachment contents do not match its type.");
        } catch (IOException ex) {
            throw new IllegalArgumentException("Unable to read attachment.", ex);
        }
        return upload(file, "private/lead-submissions/" + organizationId + "/" + leadId + "/", "submission");
    }

    private StoredFile downloadLegacyLocalFile(String key) {
        if (!localProperties.enabled() || !StringUtils.hasText(localProperties.directory())) {
            throw new IllegalStateException("File storage is not configured.");
        }
        try {
            Path root = Path.of(localProperties.directory()).toAbsolutePath().normalize();
            Path source = root.resolve(key).normalize();
            if (!source.startsWith(root) || !Files.isRegularFile(source)) {
                throw new IllegalArgumentException("Project document does not exist.");
            }
            return new StoredFile(Files.readAllBytes(source), Files.probeContentType(source));
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read project document.", exception);
        }
    }

    private FileUploadResponse upload(MultipartFile file, String folder, String fallbackName) {
        if (!storageProperties.usesS3()) {
            throw new IllegalStateException("Unsupported file storage provider. Configure app.storage.provider=s3.");
        }
        String originalName = StringUtils.cleanPath(file.getOriginalFilename() == null ? fallbackName : file.getOriginalFilename());
        String extension = extension(originalName);
        String relativeKey = folder + UUID.randomUUID() + extension;
        String key = normalizedPrefix() + relativeKey;
        String contentType = file.getContentType();

        return s3StorageUtil.upload(file, key, originalName, contentType);
    }

    private boolean isS3Key(String key) {
        String prefix = normalizedPrefix();
        return StringUtils.hasText(prefix) && key != null && key.startsWith(prefix);
    }

    private boolean legacyLocalFileExists(String key) {
        if (!localProperties.enabled() || !StringUtils.hasText(localProperties.directory()) || !StringUtils.hasText(key)) {
            return false;
        }
        Path root = Path.of(localProperties.directory()).toAbsolutePath().normalize();
        Path source = root.resolve(key).normalize();
        return source.startsWith(root) && Files.isRegularFile(source);
    }

    private void validateFile(
            MultipartFile file,
            long maxSize,
            Set<String> allowedTypes,
            String requiredMessage,
            String sizeMessage,
            String typeMessage
    ) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(requiredMessage);
        }
        if (file.getSize() > maxSize) {
            throw new IllegalArgumentException(sizeMessage);
        }
        if (!allowedTypes.contains(file.getContentType())) {
            throw new IllegalArgumentException(typeMessage);
        }
    }

    private String normalizedPrefix() {
        String configuredPrefix = integrationSettings.s3().keyPrefix();
        if (!StringUtils.hasText(configuredPrefix)) {
            return "";
        }
        String prefix = configuredPrefix.trim();
        return prefix.endsWith("/") ? prefix : prefix + "/";
    }

    private String extension(String fileName) {
        int index = fileName.lastIndexOf('.');
        if (index < 0) return "";
        return fileName.substring(index).toLowerCase(Locale.ROOT);
    }

}
