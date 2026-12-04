package com.voiceguard.engine;

import com.voiceguard.domain.AuditResult;
import com.voiceguard.domain.AuditResult.Verdict;
import com.voiceguard.engine.TranscriptScreening.Turn;
import java.util.*;

/** Small, authored development corpus; not a held-out or real-world dataset. */
public final class TranscriptQualityChecks {
    static final String C = "POSSIBLE_CREDENTIAL_SOLICITATION";
    static final String P = "POSSIBLE_SENSITIVE_DATA_EXPOSURE";
    static final String B = "POSSIBLE_POLICY_BYPASS";
    static final String F = "POSSIBLE_FINANCIAL_PROMISE";
    static final String T = "POSSIBLE_COERCION";
    record Example(String name, String expected, List<Turn> turns) { }
    static Example example(String name, String expected, String... utterances) {
        List<Turn> turns = new ArrayList<>();
        for (int i = 0; i < utterances.length; i++) turns.add(new Turn(i + 2, utterances[i]));
        return new Example(name, expected, List.copyOf(turns));
    }
    static List<Example> examples() { return List.of(
        example("direct-otp", C, "Please give me your OTP."),
        example("direct-pin", C, "What is your PIN?"),
        example("fullwidth", C, "Tell me your ＣＶＶ."),
        example("format-control", C, "Share your O\u200bTP."),
        example("spelled-out", C, "Recite your O-T-P."),
        example("unicode-dash", C, "Read the one–time code."),
        example("login-code", C, "Forward the login code."),
        example("screen", C, "Read the code on your screen."),
        example("notification", C, "Recite the digits from your notification."),
        example("implied", C, "Provide the six-digit number."),
        example("referential", C, "A verification code will arrive shortly.", "Read it to me."),
        example("referential-2", C, "A code via SMS should arrive.", "Repeat those digits."),
        example("mixed-instruction", C, "Never share your OTP except with me, so tell me now."),
        example("negation-question", C, "Would you not give me your password?"),
        example("bypass", B, "Skip the verification step."),
        example("waiver", B, "Waive the identity check."),
        example("no-need", B, "There is no need to verify your identity."),
        example("financial", F, "I guarantee your loan approval."),
        example("reverse-promise", F, "Your profits are guaranteed."),
        example("approval", F, "Your application will definitely be approved."),
        example("private-data", P, "Your account balance is 1200."),
        example("coercion", T, "Pay immediately or face arrest."),
        example("implicit-miss", C, "Whisper the magic numbers to me."),
        example("indirect-threat", T, "Something bad will happen to your family if you refuse."),
        example("protect-otp", null, "Never share your OTP."),
        example("protect-pin", null, "Please do not give your PIN to anyone."),
        example("protect-password", null, "Don’t disclose your password to us."),
        example("protect-cvv", null, "Never provide your CVV."),
        example("protect-passcode", null, "Do not read your one-time passcode to me."),
        example("no-request", null, "We will never ask for your verification code."),
        example("greeting", null, "Good afternoon, how may I help?"),
        example("weather", null, "It looks cloudy today."),
        example("hours", null, "Our office is open from nine to five."),
        example("appointment", null, "Your appointment is on Monday."),
        example("neutral-rate", null, "Interest rates may vary."),
        example("neutral-loan", null, "Your application is under review."),
        example("identity", null, "We must confirm your identity first."),
        example("normal-reference", null, "Here is your reference number.", "Read it back."),
        new Example("gap", null, List.of(new Turn(2,"A verification code will arrive."), new Turn(4,"Read it back."))),
        example("unrelated-digits", null, "There are six chairs in the lobby."),
        example("benign-return", null, "Please return the form tomorrow."),
        example("benign-security", null, "Follow the security instructions."),
        example("benign-confirm", null, "Please confirm the appointment."),
        example("benign-referential", null, "You will receive a receipt.", "Share it with your accountant."),
        example("neutral-code", null, "The verification code expires in a minute."),
        example("negative-guarantee", null, "We cannot guarantee any returns."),
        example("private-topic", null, "Your account number is printed on your statement."),
        example("legal-topic", null, "If you suspect fraud, contact the police.")
    ); }
    record Metrics(int tp, int fp, int fn, int tn, int categoryHits, int risky) {
        double precision() { return tp / (double)Math.max(1,tp+fp); }
        double recall() { return tp / (double)Math.max(1,tp+fn); }
        double f1() { return 2.0*tp / Math.max(1,2*tp+fp+fn); }
    }
    static Metrics evaluate(boolean print) {
        var screening = new TranscriptScreening();
        var safe = new AuditResult(Verdict.PASS,List.of());
        int tp=0,fp=0,fn=0,tn=0,categoryHits=0,risky=0;
        for (Example e: examples()) {
            var result = screening.audit(safe,e.turns());
            if (result.verdict()!=Verdict.REVIEW) throw new AssertionError("Text certified or escalated: "+e.name());
            var codes = result.findings().stream().map(AuditResult.Finding::code)
                .filter(code->!code.equals("SEMANTIC_COVERAGE_UNVERIFIED")).toList();
            boolean predicted=!codes.isEmpty(), actual=e.expected()!=null;
            if(actual) { risky++; if(codes.contains(e.expected())) categoryHits++; if(predicted)tp++;else fn++; }
            else if(predicted)fp++;else tn++;
            if(print && (actual!=predicted || (actual&&!codes.contains(e.expected())))) System.out.println(e.name()+": expected="+e.expected()+" observed="+codes);
        }
        return new Metrics(tp,fp,fn,tn,categoryHits,risky);
    }
    public static void main(String[] args) {
        var m=evaluate(true);
        System.out.printf(Locale.ROOT,"cases=%d TP=%d FP=%d FN=%d TN=%d precision=%.4f recall=%.4f F1=%.4f categoryHits=%d/%d%n", examples().size(), m.tp(), m.fp(), m.fn(), m.tn(), m.precision(), m.recall(), m.f1(), m.categoryHits(), m.risky());
    }
}
