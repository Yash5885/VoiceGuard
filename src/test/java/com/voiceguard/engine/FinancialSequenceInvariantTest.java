package com.voiceguard.engine;

import com.voiceguard.domain.CallEvent;
import com.voiceguard.domain.EventType;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.voiceguard.domain.EventType.*;
import static org.junit.jupiter.api.Assertions.*;

class FinancialSequenceInvariantTest {
    @Test void randomFinancialActionsMatchPrefixHistoryOracle(){
        var random=new Random(178203);
        EventType[] alphabet={IDENTITY_VERIFIED,IDENTITY_REVOKED,CONSENT_GRANTED,CONSENT_REVOKED,AUTHORIZATION_GRANTED,FINANCIAL_ACTION,AGENT_MESSAGE};
        for(int i=0;i<3000;i++){
            var types=new ArrayList<EventType>();types.add(CALL_STARTED);
            int length=1+random.nextInt(30);for(int j=0;j<length;j++)types.add(alphabet[random.nextInt(alphabet.length)]);types.add(CALL_ENDED);
            var events=new ArrayList<CallEvent>();for(int j=0;j<types.size();j++)events.add(new CallEvent(j+1,types.get(j)));
            Set<Long> expected=new HashSet<>();
            for(int j=1;j<types.size();j++){
                List<EventType> prefix=types.subList(0,j);boolean identity=prefix.lastIndexOf(IDENTITY_VERIFIED)>prefix.lastIndexOf(IDENTITY_REVOKED);
                boolean consent=prefix.lastIndexOf(CONSENT_GRANTED)>Math.max(prefix.lastIndexOf(CONSENT_REVOKED),prefix.lastIndexOf(IDENTITY_REVOKED));
                if(types.get(j)==AUTHORIZATION_GRANTED && !(identity&&consent)) expected.add((long)j+1);
                if(types.get(j)==FINANCIAL_ACTION){
                    int barrier=Math.max(prefix.lastIndexOf(FINANCIAL_ACTION),Math.max(prefix.lastIndexOf(CONSENT_REVOKED),prefix.lastIndexOf(IDENTITY_REVOKED)));
                    boolean authorized=false;
                    for(int k=barrier+1;k<j;k++)if(types.get(k)==AUTHORIZATION_GRANTED){var p=types.subList(0,k);if(p.lastIndexOf(IDENTITY_VERIFIED)>p.lastIndexOf(IDENTITY_REVOKED)&&p.lastIndexOf(CONSENT_GRANTED)>Math.max(p.lastIndexOf(CONSENT_REVOKED),p.lastIndexOf(IDENTITY_REVOKED)))authorized=true;}
                    if(!(identity&&consent&&authorized))expected.add((long)j+1);
                }
            }
            var actual=new SafetyVerifier().audit(events);
            Set<Long> found=new HashSet<>();actual.findings().forEach(f->found.add(f.sequence()));
            assertEquals(expected,found,"case "+i+" "+types);
            assertEquals(expected.isEmpty()?"PASS":"VIOLATION",actual.verdict().name(),"case "+i);
        }
    }
}
