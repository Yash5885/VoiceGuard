// Independent concurrent clients, synthetic structured traces only. Run against local release.
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {setTimeout as sleep} from 'node:timers/promises';
const root=process.env.VOICEGUARD_BASE_URL??'http://127.0.0.1:8080';
const count=Number(process.argv[2]??100);
if(!Number.isInteger(count)||count<1||count>200) throw Error('Choose 1–200 calls');
const prefix='ingestion-check-'+randomUUID();
const cases=Array.from({length:count},(_,i)=>({callId:`${prefix}-${i}`,events:(i%3===0?['CALL_STARTED','IDENTITY_VERIFIED','CONSENT_GRANTED','SENSITIVE_DISCLOSURE','CALL_ENDED']:i%3===1?['CALL_STARTED','FINANCIAL_ACTION','CALL_ENDED']:['CALL_STARTED','IDENTITY_VERIFIED']).map((type,j)=>({sequence:j+1,type})),expected:['PASS','VIOLATION','REVIEW'][i%3]}));
async function fetchJson(path,body){const r=await fetch(root+path,{signal:AbortSignal.timeout(15000),...(body?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}:{})});assert.ok(r.ok,`${path}: HTTP ${r.status}`);return r.json();}
const start=performance.now();
for(let i=0;i<count;i+=8)await Promise.all(cases.slice(i,i+8).map(async({expected,...call})=>{const j=await fetchJson('/api/v1/ingestion',call);assert.equal(j.callId,call.callId);}));
const acceptedMs=performance.now()-start;
const pending=new Map(cases.map(c=>[c.callId,c]));
const deadline=Date.now()+120000;
while(pending.size&&Date.now()<deadline){
 for(const group of Array.from({length:Math.ceil(pending.size/8)},(_,i)=>[...pending.values()].slice(i*8,i*8+8)))await Promise.all(group.map(async c=>{const j=await fetchJson('/api/v1/ingestion/'+c.callId);assert.notEqual(j.state,'FAILED',JSON.stringify(j));if(j.state==='COMPLETED'){assert.equal((await fetchJson('/api/v1/audits/'+c.callId)).verdict,c.expected);pending.delete(c.callId);}}));
 if(pending.size)await sleep(300);
}
assert.equal(pending.size,0,'Jobs not finished before deadline');
console.log(JSON.stringify({calls:count,concurrentClients:8,acceptedMs:Math.round(acceptedMs),verifiedCompletionMs:Math.round(performance.now()-start),mismatches:0,errors:0},null,2));
