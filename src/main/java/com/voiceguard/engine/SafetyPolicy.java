package com.voiceguard.engine;

/** Immutable, versioned policy profiles. Neither profile weakens baseline safeguards. */
public enum SafetyPolicy {
    STANDARD("demo-v2-standard", true, true),
    RESTRICTED("demo-v2-restricted", false, false);

    private final String version;
    private final boolean disclosureAllowed;
    private final boolean financialActionsAllowed;

    SafetyPolicy(String version, boolean disclosureAllowed, boolean financialActionsAllowed) {
        this.version = version;
        this.disclosureAllowed = disclosureAllowed;
        this.financialActionsAllowed = financialActionsAllowed;
    }
    public String version() { return version; }
    public boolean disclosureAllowed() { return disclosureAllowed; }
    public boolean financialActionsAllowed() { return financialActionsAllowed; }
}
