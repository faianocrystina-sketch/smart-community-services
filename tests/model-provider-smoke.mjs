/** Actual configured provider smoke checks. No replacement responses; no secrets in the report. */
import assert from 'node:assert/strict';
import {mkdir,writeFile} from 'node:fs/promises';
const base=(process.env.TEST_BASE_URL||'http://localhost:8088').replace(/\/$/,'')+'/api/v1';
const cookies=new Map();let csrf;
async function request(method,path,data){
  const headers={Cookie:[...cookies].map(([k,v])=>`${k}=${v}`).join('; ')};
  if(csrf&&method!=='GET')headers[csrf.headerName]=csrf.token;
  if(data!==undefined)headers['Content-Type']='application/json';
  const response=await fetch(base+path,{method,headers,body:data===undefined?undefined:JSON.stringify(data),signal:AbortSignal.timeout(260000)});
  for(const raw of response.headers.getSetCookie()){const pair=raw.split(';')[0],i=pair.indexOf('=');cookies.set(pair.slice(0,i),pair.slice(i+1));}
  const result=await response.json();assert.equal(response.status,200,`${path}: HTTP ${response.status}`);return result;
}
csrf=await request('GET','/auth/csrf');
await request('POST','/auth/login',{username:process.env.TEST_ADMIN_USERNAME||'admin',password:process.env.DEMO_PASSWORD||'Community123!'});
csrf=await request('GET','/auth/csrf');
const capabilities=await request('GET','/assistant/capabilities');
const report={createdAt:new Date().toISOString(),kind:'REAL_CONFIGURED_PROVIDER',providers:[],note:'连接成功仅验证传输和基本输出，不代表场景识别准确率或知识答案支持率通过。'};
for(const kind of ['text','vision','embedding']){
  if(!capabilities[kind]?.configured){report.providers.push({kind,status:'NOT_CONFIGURED'});console.log(`${kind}: NOT_CONFIGURED`);continue;}
  const result=await request('POST','/assistant/providers/test',{kind});
  report.providers.push({kind,status:result.success?'PASSED':'FAILED',...result});
  console.log(`${kind}: ${result.success?'PASSED':'FAILED'} (${result.latencyMs} ms)`);
}
await mkdir('output/acceptance',{recursive:true});
await writeFile('output/acceptance/real-provider-smoke.json',JSON.stringify(report,null,2));
if(report.providers.every(p=>p.status==='NOT_CONFIGURED'))console.log('未配置任何真实模型；未执行真实调用。');
if(report.providers.some(p=>p.status==='FAILED'))process.exitCode=1;
