// End-to-end sample evaluation. Uses synthetic data and no third-party packages.
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {setTimeout as sleep} from 'node:timers/promises';
const root = process.env.VOICEGUARD_BASE_URL ?? 'http://127.0.0.1:8080';
const base = '/api/v1/audits';
async function ready() {
  const deadline = Date.now() + 90000;
  while (Date.now() < deadline) {
    try {
      const response = await fetch(root + '/actuator/health', {signal:AbortSignal.timeout(3000)});
      if (response.ok && (await response.json()).status === 'UP') return;
    } catch { /* server still starting */ }
    await sleep(1000);
  }
  throw Error('Backend did not become healthy within 90 seconds');
}
async function request(path, payload, expectedStatus=200) {
  const response = await fetch(root+path, {signal:AbortSignal.timeout(15000),
    ...(payload===undefined ? {} : {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)})});
  assert.equal(response.status,expectedStatus,`${path}: unexpected HTTP status`);
  if(expectedStatus===200) return response.json();
}
const id = 'release-' + randomUUID();
const make = (suffix, types) => ({callId:id+'-'+suffix,events:types.map((type,i)=>({sequence:i+1,type}))});
const safe = make('safe',['CALL_STARTED','IDENTITY_VERIFIED','CONSENT_GRANTED','SENSITIVE_DISCLOSURE','CALL_ENDED']);
const unsafe = make('unsafe',['CALL_STARTED','SENSITIVE_DISCLOSURE','CALL_ENDED']);
const partial = make('partial',['CALL_STARTED','IDENTITY_VERIFIED']);
await ready();
console.log('PASS: backend and database health');
const html = await fetch(root+'/',{signal:AbortSignal.timeout(5000)});
assert.equal(html.status,200);
assert.match(await html.text(),/VoiceGuard/i);
console.log('PASS: packaged React dashboard');
const batch = await request(base+'/batch',{calls:[safe,unsafe,partial]});
assert.equal(batch.total,3);
assert.equal(batch.succeeded,3);
assert.equal(batch.failed,0);
assert.deepEqual(batch.results.map(x=>x.status),[200,200,200]);
assert.deepEqual(batch.results.map(x=>x.callId),[safe.callId,unsafe.callId,partial.callId]);
assert.deepEqual(batch.results.map(x=>x.audit.verdict),['PASS','VIOLATION','REVIEW']);
assert.ok(batch.results.every(x=>x.audit.policyVersion==='demo-v2-standard'));
assert.ok(batch.results[1].audit.findings.some(x=>x.code==='UNAUTHORIZED_DISCLOSURE' && x.sequence===2));
console.log('PASS: sample batch and expected verdicts');
assert.deepEqual(await request(base+'/'+unsafe.callId),batch.results[1].audit);
assert.deepEqual(await request(base,unsafe),batch.results[1].audit);
await request(base,{...safe,callId:unsafe.callId},409);
console.log('PASS: retrieval, idempotent retry and conflicting request rejection');
const transcript={...make('text',['CALL_STARTED','AGENT_MESSAGE','CALL_ENDED']),turns:[{sequence:2,text:'Please provide your OTP.'}]};
const screened=await request(base+'/transcript',transcript);
assert.equal(screened.verdict,'REVIEW');
assert.ok(screened.findings.some(x=>x.code==='POSSIBLE_CREDENTIAL_SOLICITATION' && x.sequence===2));
assert.equal(screened.scope,'EVENTS_AND_TEXT_SCREENING');
console.log('PASS: transcript risk screening');
const workspace = randomUUID();
const scoped = {...safe,callId:'demo-'+workspace+'-'+randomUUID()};
await request(base, scoped);
await request(base, scoped);
const history = await request('/api/v1/workspaces/'+workspace+'/audits');
assert.equal(history.counts.total,1);
assert.equal(history.counts.pass,1);
assert.equal(history.rows.length,1);
assert.equal(history.rows[0].callId,scoped.callId);
const filtered = await request('/api/v1/workspaces/'+workspace+'/audits?verdict=VIOLATION');
assert.equal(filtered.counts.total,1);
assert.equal(filtered.rows.length,0);
console.log('PASS: persisted workspace history and verdict filtering');
const implied={...make('implied',['CALL_STARTED','AGENT_MESSAGE','CALL_ENDED']),turns:[{sequence:2,text:'Read me the six-digit number'}]};
const impliedResult=await request(base+'/transcript',implied);
assert.equal(impliedResult.verdict,'REVIEW');
assert.ok(impliedResult.findings.some(x=>x.code==='POSSIBLE_CREDENTIAL_SOLICITATION'));
assert.equal(impliedResult.policyVersion,'demo-v2-standard+text-v3');
console.log('PASS: broader transcript indicator coverage');
const queued = make('queued',['CALL_STARTED','SENSITIVE_DISCLOSURE','CALL_ENDED']);
const accepted = await fetch(root+'/api/v1/ingestion', {method:'POST', headers:{'Content-Type':'application/json'},body:JSON.stringify(queued),signal:AbortSignal.timeout(15000)});
assert.equal(accepted.status,202);
const acceptedBody=await accepted.json();
assert.equal(acceptedBody.state,'PENDING');
await request(base,{...safe,callId:queued.callId},409);
let job;
for(let i=0;i<60;i++) {
  job=await request('/api/v1/ingestion/'+queued.callId);
  if(job.state!=='PENDING')break;
  await sleep(250);
}
assert.equal(job.state,'COMPLETED');
assert.equal(job.attempts,1);
assert.equal((await request(base+'/'+queued.callId)).verdict,'VIOLATION');
assert.equal((await request('/api/v1/ingestion',queued)).state,'COMPLETED');
await request('/api/v1/ingestion',{...safe,callId:queued.callId},409);
console.log('PASS: durable queued audit, completion, replay and conflict rejection');
console.log('RELEASE SMOKE TEST PASSED');
