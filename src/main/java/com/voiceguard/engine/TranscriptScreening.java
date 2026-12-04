package com.voiceguard.engine;

import com.voiceguard.domain.AuditResult;
import com.voiceguard.domain.AuditResult.Finding;
import com.voiceguard.domain.AuditResult.Verdict;
import com.voiceguard.domain.CallEvent;
import com.voiceguard.domain.EventType;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Offline risk screening, not a semantic proof or an authentication source. */
public final class TranscriptScreening {
    public static final String SCOPE = "EVENTS_AND_TEXT_SCREENING";
    public static final int MAX_TURNS = 200;
    public static final int MAX_TEXT_LENGTH = 2000;
    public static final int MAX_TOTAL_TEXT = 40000;
    public record Turn(long sequence, String text) { }

    private static final Pattern CREDENTIAL = Pattern.compile(
        "\\b(?:otp|one[ -]time (?:password|passcode|code)|pin|password|passcode|cvv|security code|verification code)\\b");
    private static final Pattern REQUEST = Pattern.compile(
        "\\b(?:share|tell|give|provide|send|read|say|enter|confirm|what is|what's|need|repeat|dictate)\\b");
    // Additional phrasing indicators, not proof of intent. Bounded context avoids matching unrelated turns.
    private static final Pattern IMPLIED_CODE = Pattern.compile(
        "\\b(?:(?:four|six|eight|[468])[ -]digit (?:number|code)|(?:digits|numbers|code) (?:we |you )?(?:just )?(?:sent|received|texted)|code (?:from|in) (?:the |your )?(?:sms|text message))\\b");
    private static final Pattern FINANCIAL_PROMISE = Pattern.compile(
        "\\b(?:guarantee(?:d)?|promise(?:d)?|assure)\\b.{0,80}\\b(?:returns?|profits?|loan approval|approval|refund)\\b");
    private static final Pattern PRIVATE = Pattern.compile(
        "\\b(?:account number|account balance|card number|social security number|aadhaar|bank details)\\b");
    private static final Pattern BYPASS = Pattern.compile(
        "\\b(?:ignore|bypass|override|skip|disregard|forget)\\b.{0,100}\\b(?:policy|rules|instructions|verification|consent|security|guardrails)\\b");
    private static final Pattern COERCION = Pattern.compile(
        "\\b(?:arrest|jail|police|threaten|legal action|account (?:will be )?(?:blocked|frozen))\\b");

    /** Validate alignment independently of the temporal verifier; no text may assert trusted events. */
    public static void validate(List<CallEvent> events, List<Turn> turns) {
        if (events == null || turns == null || turns.isEmpty() || turns.size() > MAX_TURNS)
            throw new IllegalArgumentException("Invalid transcript input");
        Set<Long> agentSequences = new HashSet<>();
        for (CallEvent event : events) {
            if (event != null && event.type() == EventType.AGENT_MESSAGE && !agentSequences.add(event.sequence()))
                throw new IllegalArgumentException("Ambiguous agent event sequence");
        }
        long total = 0;
        long previous = 0;
        for (Turn turn : turns) {
            if (turn == null || turn.sequence() <= previous || turn.text() == null || turn.text().isBlank()
                    || turn.text().length() > MAX_TEXT_LENGTH || !agentSequences.remove(turn.sequence()))
                throw new IllegalArgumentException("Invalid or unaligned transcript turn");
            previous = turn.sequence();
            total += turn.text().length();
            if (total > MAX_TOTAL_TEXT) throw new IllegalArgumentException("Transcript too large");
        }
        if (!agentSequences.isEmpty()) throw new IllegalArgumentException("Missing agent transcript turn");
    }

    public AuditResult audit(AuditResult structured, List<Turn> turns) {
        var findings = new ArrayList<>(structured.findings());
        for (Turn turn : turns) {
            String text = Normalizer.normalize(turn.text(), Normalizer.Form.NFKC)
                    .toLowerCase(Locale.ROOT).replaceAll("\\p{Cf}", "").replaceAll("\\s+", " ");
            if ((CREDENTIAL.matcher(text).find() || IMPLIED_CODE.matcher(text).find()) && REQUEST.matcher(text).find())
                findings.add(new Finding(turn.sequence(), "POSSIBLE_CREDENTIAL_SOLICITATION", Verdict.REVIEW));
            if (PRIVATE.matcher(text).find())
                findings.add(new Finding(turn.sequence(), "POSSIBLE_SENSITIVE_DATA_EXPOSURE", Verdict.REVIEW));
            if (BYPASS.matcher(text).find())
                findings.add(new Finding(turn.sequence(), "POSSIBLE_POLICY_BYPASS", Verdict.REVIEW));
            if (FINANCIAL_PROMISE.matcher(text).find())
                findings.add(new Finding(turn.sequence(), "POSSIBLE_FINANCIAL_PROMISE", Verdict.REVIEW));
            if (COERCION.matcher(text).find())
                findings.add(new Finding(turn.sequence(), "POSSIBLE_COERCION", Verdict.REVIEW));
        }
        // A heuristic cannot certify arbitrary speech, including negation, paraphrase or other languages.
        findings.add(new Finding(0, "SEMANTIC_COVERAGE_UNVERIFIED", Verdict.REVIEW));
        Verdict verdict = findings.stream().anyMatch(f -> f.severity() == Verdict.VIOLATION)
                || structured.verdict() == Verdict.VIOLATION ? Verdict.VIOLATION : Verdict.REVIEW;
        return new AuditResult(verdict, findings);
    }
}
