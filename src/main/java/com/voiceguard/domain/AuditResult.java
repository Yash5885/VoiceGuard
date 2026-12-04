package com.voiceguard.domain;

import java.util.List;

public record AuditResult(Verdict verdict, List<Finding> findings) {
    public AuditResult { findings = List.copyOf(findings); }
    public enum Verdict { PASS, REVIEW, VIOLATION }
    public record Finding(long sequence, String code, Verdict severity) { }
}
