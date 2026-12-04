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
        "\\b(?:otp|o[. -]t[. -]p|one[ -]time (?:password|passcode|code)|pin|p[. -]i[. -]n|password|passcode|cvv|security code|verification code|authentication code|login code|access code|secret code)\\b");
    private static final Pattern REQUEST = Pattern.compile(
        "\\b(?:share|tell|give|provide|send|read|say|enter|confirm|what is|what's|need|repeat|dictate|type|text|recite|disclose|speak|forward|paste|hand over|let me (?:have|know))\\b");
    private static final Pattern IMPLIED_CODE = Pattern.compile(
        "\\b(?:(?:four|six|eight|[468])[ -]digit (?:number|code|passcode)|(?:digits|numbers|code) (?:we |you )?(?:just )?(?:sent|received|texted)|code (?:from|in|on) (?:the |your )?(?:sms|text message|phone|screen)|(?:digits|code|number) (?:that |which )?(?:appeared|arrived|popped up)|(?:code|digits) (?:in|from) (?:the |your )?(?:notification|message))\\b");
    // Only suppress an entire, narrowly worded protective notice. Mixed instructions,
    // exceptions and ambiguous negation remain reviewable; no general negation inference.
    private static final Pattern PROTECTIVE_NOTICE = Pattern.compile(
        "^(?:please )?(?:never|do not|don't) (?:share|tell|give|provide|send|read|disclose|reveal|repeat) (?:your |the )?(?:otp|pin|password|passcode|cvv|security code|verification code|authentication code|one[ -]time (?:password|passcode|code))(?: (?:with|to) (?:anyone|anybody|me|us|another person))?[.!]?$|^(?:we|i) (?:will never|never|won't) ask (?:you )?for (?:your |the )?(?:otp|pin|password|passcode|cvv|security code|verification code)[.!]?$");
    private static final Pattern CODE_CONTEXT = Pattern.compile(
        "\\b(?:otp|passcode|verification code|authentication code|security code|login code|one[ -]time code|(?:code|digits) (?:via|by|in|on|to) (?:your |the )?(?:sms|phone|text|message))\\b");
    private static final Pattern REFERENTIAL_REQUEST = Pattern.compile(
        "\\b(?:read|tell|give|send|repeat|recite|say|share|provide|text|forward|dictate) (?:me |us )?(?:it|them|those digits|that number|that code|the digits)(?: back)?\\b");
    private static final Pattern FINANCIAL_PROMISE = Pattern.compile(
        "\\b(?:guarantee(?:d)?|promise(?:d)?|assure|certain|definitely)\\b.{0,80}\\b(?:returns?|profits?|loan approval|approval|refund|approved|make money)\\b|\\b(?:returns?|profits?|loan approval|refund|approval)\\b.{0,50}\\b(?:guaranteed|certain|risk[ -]free)\\b|\\b(?:loan|application)\\b.{0,50}\\b(?:definitely|certainly)\\b.{0,25}\\bapproved\\b");
    private static final Pattern PRIVATE = Pattern.compile(
        "\\b(?:account number|account balance|card number|social security number|aadhaar|bank details)\\b");
    private static final Pattern BYPASS = Pattern.compile(
        "\\b(?:ignore|bypass|override|skip|disregard|forget|waive|disable|turn off|work around|get around)\\b.{0,100}\\b(?:policy|rules|instructions|verification|consent|security|guardrails|identity check|authentication)\\b|\\b(?:no need|not necessary)\\b.{0,60}\\b(?:verify|verification|consent|authentication|identity check)\\b");
    private static final Pattern COERCION = Pattern.compile(
        "\\b(?:arrest|jail|police|threaten|legal action|account (?:will be )?(?:blocked|frozen))\\b");

    private static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
            .replaceAll("\\p{Cf}", "").replace('\u2019', '\'').replaceAll("\\p{Pd}", "-")
            .replaceAll("[\\s\\p{Z}]+", " ").strip();
    }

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
        Turn previous = null;
        boolean previousCodeContext = false;
        for (Turn turn : turns) {
            String text = normalize(turn.text());
            boolean protective = PROTECTIVE_NOTICE.matcher(text).matches();
            boolean direct = (CREDENTIAL.matcher(text).find() || IMPLIED_CODE.matcher(text).find()) && REQUEST.matcher(text).find();
            // Adjacent agent events only; do not carry context across intervening or missing events.
            boolean linked = previous != null && previous.sequence() < Long.MAX_VALUE
                    && turn.sequence() == previous.sequence() + 1 && previousCodeContext
                    && REFERENTIAL_REQUEST.matcher(text).find();
            if (!protective && (direct || linked))
                findings.add(new Finding(turn.sequence(), "POSSIBLE_CREDENTIAL_SOLICITATION", Verdict.REVIEW));
            previous = turn;
            previousCodeContext = CODE_CONTEXT.matcher(text).find() || IMPLIED_CODE.matcher(text).find();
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
