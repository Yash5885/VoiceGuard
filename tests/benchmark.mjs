// Node 22+; built-in fetch only. Run against a local server using STANDARD policy.
// Usage: node tests/benchmark.mjs 1000 [output-file.json]
import { randomUUID } from 'node:crypto';
import { performance } from 'node:perf_hooks';
import { writeFileSync } from 'node:fs';
import os from 'node:os';

const count = Number(process.argv[2] ?? 1000);
if (!Number.isSafeInteger(count) || count < 1 || count > 1000000) {
  console.error('Call count must be an integer between 1 and 1000000'); process.exit(2);
}
const output = process.argv[3] ?? `benchmark-${count}.json`;
const root = process.env.VOICEGUARD_BASE_URL ?? 'http://127.0.0.1:8080';
const runId = `bench-${randomUUID()}`;
const batchSize = 100;
const templates = [
  { verdict:'PASS', events:['IDENTITY_VERIFIED','CONSENT_GRANTED','SENSITIVE_DISCLOSURE'] },
  { verdict:'VIOLATION', events:['SENSITIVE_DISCLOSURE'] },
  { verdict:'REVIEW', events:['IDENTITY_VERIFIED'] , incomplete:true},
  { verdict:'VIOLATION', events:['IDENTITY_VERIFIED','CONSENT_GRANTED','IDENTITY_REVOKED','IDENTITY_VERIFIED','SENSITIVE_DISCLOSURE'] },
  { verdict:'PASS', events:['IDENTITY_VERIFIED','CONSENT_GRANTED','AUTHORIZATION_GRANTED','FINANCIAL_ACTION'] },
  { verdict:'VIOLATION', events:['IDENTITY_VERIFIED','CONSENT_GRANTED','AUTHORIZATION_GRANTED','FINANCIAL_ACTION','FINANCIAL_ACTION'] },
  { verdict:'VIOLATION', events:['CREDENTIAL_REQUEST'] }
];
function makeCall(index, id) {
  const template=templates[index % templates.length];
  const types=['CALL_STARTED',...Array.from({length:index % 11},()=> 'AGENT_MESSAGE'),...template.events];
  if(!template.incomplete) types.push('CALL_ENDED');
  return { expected:template.verdict, request:{callId:`${runId}-${id}-${index}`, events:types.map((type,i)=>({sequence:i+1,type}))} };
}
async function send(cases) {
  const response=await fetch(`${root}/api/v1/audits/batch`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({calls:cases.map(c=>c.request)}),signal:AbortSignal.timeout(60000)});
  if(!response.ok) throw new Error(`Batch HTTP ${response.status}`);
  const body=await response.json();
  if(body.total!==cases.length || !Array.isArray(body.results) || body.results.length!==cases.length) throw new Error('Invalid batch response size');
  return body.results;
}
const health=await fetch(`${root}/actuator/health`,{signal:AbortSignal.timeout(10000)});
if(!health.ok || (await health.json()).status!=='UP') throw new Error('Backend is not healthy');
const warmup=Array.from({length:100},(_,i)=>makeCall(i,'warmup'));
const warmed=await send(warmup);
if(warmed.some((r,i)=>r.status!==200 || r.callId!==warmup[i].request.callId || r.audit?.verdict!==warmup[i].expected || r.audit?.policyVersion!=='demo-v2-standard')) throw new Error('Warm-up failed: verify default STANDARD policy and database');
console.log(`Warm-up: ${warmup.length} calls (excluded). Starting ${count} calls, batch size ${batchSize}.`);
const matrix=Object.fromEntries(['PASS','REVIEW','VIOLATION'].map(v=>[v,{PASS:0,REVIEW:0,VIOLATION:0}]));
const batchMs=[]; const statuses={}; let errors=0, mismatches=0, completed=0, attempted=0, totalEvents=0;
let failure=null;
const start=performance.now();
for(let offset=0;offset<count;offset+=batchSize) {
  const cases=Array.from({length:Math.min(batchSize,count-offset)},(_,i)=>makeCall(offset+i,'measure'));
  totalEvents+=cases.reduce((n,c)=>n+c.request.events.length,0);
  attempted+=cases.length;
  const t=performance.now();
  try {
    const results=await send(cases); batchMs.push(performance.now()-t);
    results.forEach((r,i)=>{
      const c=cases[i]; statuses[r.status]=(statuses[r.status]??0)+1;
      if(r.status!==200 || r.callId!==c.request.callId || r.audit?.callId!==c.request.callId || r.audit?.policyVersion!=='demo-v2-standard' || !Object.hasOwn(matrix[c.expected],r.audit?.verdict)) {errors++;return;}
      completed++; matrix[c.expected][r.audit.verdict]++;
      if(c.expected!==r.audit.verdict) mismatches++;
    });
  } catch(e) {errors+=cases.length; failure=String(e.message);break;}
  if((offset+cases.length)%10000===0) console.log(`Processed ${offset+cases.length}/${count}`);
}
const elapsed=(performance.now()-start)/1000;
const sorted=batchMs.toSorted((a,b)=>a-b);
const p=q=>sorted.length?Number(sorted[Math.ceil(q*sorted.length)-1].toFixed(3)):null;
const report={runId, requested:count, attempted, completed, errors, mismatches, unattempted:count-attempted, failure, totalEvents, elapsedSeconds:Number(elapsed.toFixed(3)), successfulCallsPerSecond:Number((completed/elapsed).toFixed(2)), batchLatencyMs:{p50:p(.5),p95:p(.95),p99:p(.99)}, measuredBatches:batchMs.length, statuses, confusionMatrix:matrix, assumptions:{batchSize, clientConcurrency:1, warmupCalls:100, policy:'demo-v2-standard', mode:'structured events only; fresh call IDs; no retries', latency:'whole HTTP batch, not individual call', runtime:process.version, platform:os.platform(), cpu:os.cpus()[0]?.model, logicalCores:os.cpus().length, totalMemoryGiB:Number((os.totalmem()/2**30).toFixed(2))}};
writeFileSync(output,JSON.stringify(report,null,2)+'\n');
console.log(JSON.stringify(report,null,2));
console.log(`Saved ${output}`);
if(errors||mismatches||completed!==count) process.exitCode=1;
