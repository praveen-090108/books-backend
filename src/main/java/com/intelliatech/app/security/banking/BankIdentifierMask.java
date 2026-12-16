package com.intelliatech.app.security.banking;

/** Safe display value for a historical receipt snapshot, never used for payment routing. */
public final class BankIdentifierMask {
    private BankIdentifierMask() {}

    public static String receiptAccount(String value) {
        if (value == null) return null;
        String trimmed = value.strip();
        if (trimmed.isEmpty()) return "";
        if (trimmed.matches("XXXX [0-9]{4}")) return trimmed;
        // Preserve only a numeric suffix, never return a complete short identifier.
        // A recognized old placeholder may legitimately contain only its visible suffix.
        if (trimmed.matches("(?i)[X*•][X*•\\s-]+[0-9]{4}")) return "XXXX " + trimmed.substring(trimmed.length() - 4);
        String compact = trimmed.replaceAll("[\\s-]", "");
        if (compact.matches("[A-Za-z0-9]{5,}[0-9]{4}|[0-9]{5,}"))
            return "XXXX " + compact.substring(compact.length() - 4);
        return "XXXX";
    }
}
