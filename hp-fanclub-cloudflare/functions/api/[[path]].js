// All API routes live here: /api/*   (Cloudflare Pages Functions + D1)
const CHARS={'harry-potter':['Harry Potter','Gryffindor'],'hermione-granger':['Hermione Granger','Gryffindor'],'ron-weasley':['Ron Weasley','Gryffindor'],'ginny-weasley':['Ginny Weasley','Gryffindor'],
'albus-dumbledore':['Albus Dumbledore','Gryffindor'],'minerva-mcgonagall':['Minerva McGonagall','Gryffindor'],'rubeus-hagrid':['Rubeus Hagrid','Gryffindor'],
'sirius-black':['Sirius Black','Gryffindor'],'neville-longbottom':['Neville Longbottom','Gryffindor'],'severus-snape':['Severus Snape','Slytherin'],
'lord-voldemort':['Lord Voldemort','Slytherin'],'draco-malfoy':['Draco Malfoy','Slytherin'],'luna-lovegood':['Luna Lovegood','Ravenclaw'],'cho-chang':['Cho Chang','Ravenclaw'],'cedric-diggory':['Cedric Diggory','Hufflepuff']};
// HPFT answer key (index of the correct option in the ORIGINAL option order). Kept on the server only.
const KEY=[0,2,1,1,2,2,1,1,0,2,3,1,0,1,2], PASS_MAX_WRONG=2;
const COLORS=['Yellow','Mint','Blue','Pink','Lilac'];
const MEMBER_TTL=30*864e5, ADMIN_TTL=12*36e5, WINDOW=6e5, MAX_FAILS=5;

const MAX_RAW=1200000, MAX_B64=1600000;   // one file: 1.2 MB (stored as base64 text in D1, row limit is 2 MB)
const MAX_FILES_TOTAL=280*1048576;   // ~375 MB once stored as base64
const RX=['\u{1F44D}','\u2764\uFE0F','\u{1F602}','\u{1F62E}','\u{1F622}','\u{1F389}'];   // allowed reactions

// Upgrades an existing database in place the first time the API runs (no manual SQL needed).
let schemaReady=null;
function ensureSchema(env){return schemaReady??=(async()=>{
  const cols=(await env.DB.prepare('PRAGMA table_info(chat)').all()).results.map(c=>c.name);
  const add=[['file_id','TEXT'],['reply_to','INTEGER'],['nonce','TEXT'],['deleted','INTEGER NOT NULL DEFAULT 0'],['upd','INTEGER NOT NULL DEFAULT 0'],['to_char','TEXT']].filter(([n])=>!cols.includes(n));
  await env.DB.batch([
    env.DB.prepare('CREATE TABLE IF NOT EXISTS files(id TEXT PRIMARY KEY, char_id TEXT NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, w INTEGER NOT NULL DEFAULT 0, h INTEGER NOT NULL DEFAULT 0, data TEXT NOT NULL, ts INTEGER NOT NULL)'),
    env.DB.prepare('CREATE TABLE IF NOT EXISTS reactions(msg_id INTEGER NOT NULL, char_id TEXT NOT NULL, emoji TEXT NOT NULL, PRIMARY KEY(msg_id,char_id,emoji))'),
    env.DB.prepare('CREATE TABLE IF NOT EXISTS push_subs(endpoint TEXT PRIMARY KEY, char_id TEXT, ts INTEGER NOT NULL)'),
    env.DB.prepare('CREATE TABLE IF NOT EXISTS pushq(id INTEGER PRIMARY KEY AUTOINCREMENT, endpoint TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, tag TEXT NOT NULL, tab TEXT NOT NULL, ts INTEGER NOT NULL)'),
    env.DB.prepare('CREATE TABLE IF NOT EXISTS calls(id TEXT PRIMARY KEY, caller TEXT NOT NULL, callee TEXT NOT NULL, kind TEXT NOT NULL, state TEXT NOT NULL, offer TEXT NOT NULL, answer TEXT, created INTEGER NOT NULL, ts INTEGER NOT NULL)'),
    ...add.map(([n,t])=>env.DB.prepare(`ALTER TABLE chat ADD COLUMN ${n} ${t}`))]);
  await env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_chat_to ON chat(to_char)').run();
})().catch(e=>{schemaReady=null;throw e})}

const enc=new TextEncoder();
const J=(o,s=200)=>new Response(JSON.stringify(o),{status:s,headers:{'content-type':'application/json','cache-control':'no-store'}});
const fail=(s,error,code)=>J({error,code},s);
const norm=t=>String(t||'').normalize('NFC').replace(/\s+/g,'').toLowerCase();
const b64=u=>btoa(String.fromCharCode(...u));
const unb64=s=>Uint8Array.from(atob(s),c=>c.charCodeAt(0));
const hex=u=>[...u].map(x=>x.toString(16).padStart(2,'0')).join('');
const sha=async s=>new Uint8Array(await crypto.subtle.digest('SHA-256',enc.encode(s)));
const eq=(a,b)=>{if(a.length!==b.length)return false;let d=0;for(let i=0;i<a.length;i++)d|=a[i]^b[i];return d===0};
async function pbkdf2(pw,salt){const k=await crypto.subtle.importKey('raw',enc.encode(pw),'PBKDF2',false,['deriveBits']);
  return new Uint8Array(await crypto.subtle.deriveBits({name:'PBKDF2',salt,iterations:100000,hash:'SHA-256'},k,256))}
const readBody=async req=>{try{const t=await req.text();if(t.length>20000)return null;return JSON.parse(t)}catch{return null}};

async function throttled(env,key){const r=await env.DB.prepare('SELECT n,ts FROM throttle WHERE k=?').bind(key).first();return !!r&&r.n>=MAX_FAILS&&Date.now()-r.ts<WINDOW}
async function noteFail(env,key){const now=Date.now(),r=await env.DB.prepare('SELECT n,ts FROM throttle WHERE k=?').bind(key).first();
  if(!r||now-r.ts>=WINDOW)await env.DB.prepare('INSERT OR REPLACE INTO throttle(k,n,ts) VALUES(?,1,?)').bind(key,now).run();
  else await env.DB.prepare('UPDATE throttle SET n=n+1 WHERE k=?').bind(key).run()}
const clearFail=(env,key)=>env.DB.prepare('DELETE FROM throttle WHERE k=?').bind(key).run();

async function newSession(env,kind,char,member,ttl){const t=hex(crypto.getRandomValues(new Uint8Array(32)));
  await env.DB.prepare('INSERT INTO sessions(th,kind,char_id,member,exp) VALUES(?,?,?,?,?)').bind(hex(await sha(t)),kind,char,member,Date.now()+ttl).run();return t}
async function memberOf(env,req){const t=req.headers.get('x-member');if(!t)return null;
  const r=await env.DB.prepare("SELECT s.char_id,s.member FROM sessions s JOIN cast_roles c ON c.char_id=s.char_id AND c.member=s.member WHERE s.th=? AND s.kind='member' AND s.exp>?").bind(hex(await sha(t)),Date.now()).first();
  return r?{char:r.char_id,name:r.member}:null}
async function isAdmin(env,req){const t=req.headers.get('x-admin');if(!t)return false;
  return !!await env.DB.prepare("SELECT 1 AS x FROM sessions WHERE th=? AND kind='admin' AND exp>?").bind(hex(await sha(t)),Date.now()).first()}
const dropToken=async(env,t)=>{if(t)await env.DB.prepare('DELETE FROM sessions WHERE th=?').bind(hex(await sha(t))).run()};


/* >>> web push (VAPID, payload-less: the service worker fetches the text from /api/push/peek) */
const ub=u=>btoa(String.fromCharCode(...u)).replace(/\+/g,'-').replace(/\//g,'_').replace(/=+$/,'');
const PUSH_HOST=/^(fcm\.googleapis\.com|updates\.push\.services\.mozilla\.com|[a-z0-9.-]+\.push\.services\.mozilla\.com|[a-z0-9.-]*push\.apple\.com|[a-z0-9.-]+\.notify\.windows\.com)$/;
const goodEndpoint=e=>{try{const u=new URL(e);return e.length<=1000&&u.protocol==='https:'&&!u.port&&PUSH_HOST.test(u.hostname)}catch{return false}};
let vapidP=null;
function getVapid(env){return vapidP??=(async()=>{
  let row=await env.DB.prepare("SELECT v FROM kv WHERE k='vapid'").first();
  if(!row){const kp=await crypto.subtle.generateKey({name:'ECDSA',namedCurve:'P-256'},true,['sign','verify']);
    const jwk=await crypto.subtle.exportKey('jwk',kp.privateKey),pub=ub(new Uint8Array(await crypto.subtle.exportKey('raw',kp.publicKey)));
    await env.DB.prepare("INSERT OR IGNORE INTO kv(k,v) VALUES('vapid',?)").bind(JSON.stringify({jwk,pub})).run();
    row=await env.DB.prepare("SELECT v FROM kv WHERE k='vapid'").first()}
  const {jwk,pub}=JSON.parse(row.v);
  return {pub,key:await crypto.subtle.importKey('jwk',jwk,{name:'ECDSA',namedCurve:'P-256'},false,['sign'])}})().catch(e=>{vapidP=null;throw e})}
async function vapidHeader(env,endpoint,site){const v=await getVapid(env),part=o=>ub(enc.encode(JSON.stringify(o)));
  const unsigned=part({typ:'JWT',alg:'ES256'})+'.'+part({aud:new URL(endpoint).origin,exp:Math.floor(Date.now()/1000)+12*3600,sub:site});
  const sig=new Uint8Array(await crypto.subtle.sign({name:'ECDSA',hash:'SHA-256'},v.key,enc.encode(unsigned)));
  return `vapid t=${unsigned}.${ub(sig)}, k=${v.pub}`}
// Queue a notification for matching devices, then wake them up. cond = SQL on push_subs.
async function notify(env,site,{title,body,tag,tab,cond='1=1',args=[],ttl='86400'}){
  const subs=(await env.DB.prepare(`SELECT endpoint FROM push_subs WHERE ${cond} LIMIT 40`).bind(...args).all()).results;
  if(!subs.length)return;const now=Date.now();
  await env.DB.batch(subs.map(s=>env.DB.prepare('INSERT INTO pushq(endpoint,title,body,tag,tab,ts) VALUES(?,?,?,?,?,?)').bind(s.endpoint,title.slice(0,80),body.slice(0,160),tag,tab,now)));
  const run=Promise.all(subs.map(async s=>{try{
    const r=await fetch(s.endpoint,{method:'POST',headers:{authorization:await vapidHeader(env,s.endpoint,site),ttl,urgency:ttl==='30'?'high':'normal'}});
    if(r.status===404||r.status===410)await env.DB.batch([env.DB.prepare('DELETE FROM push_subs WHERE endpoint=?').bind(s.endpoint),env.DB.prepare('DELETE FROM pushq WHERE endpoint=?').bind(s.endpoint)])
  }catch{}}));
  await run}
/* <<< web push */

/* >>> calls (WebRTC signalling over D1; media goes peer to peer) */
const RING_MS=45000,CALL_STALE=60000;
async function incomingCall(env,char){const r=await env.DB.prepare("SELECT id,caller,kind,created FROM calls WHERE callee=? AND state='ringing' AND created>? ORDER BY created DESC LIMIT 1").bind(char,Date.now()-RING_MS).first();
  return r?{id:r.id,from:r.caller,name:CHARS[r.caller]?.[0]||'Someone',kind:r.kind,created:r.created}:null}
async function iceServers(env){
  const list=[{urls:['stun:stun.cloudflare.com:3478','stun:stun.l.google.com:19302']}];
  try{if(env.CF_TURN_KEY_ID&&env.CF_TURN_API_TOKEN){
      const r=await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${env.CF_TURN_KEY_ID}/credentials/generate`,{method:'POST',headers:{authorization:'Bearer '+env.CF_TURN_API_TOKEN,'content-type':'application/json'},body:JSON.stringify({ttl:7200})});
      if(r.ok){const j=await r.json();if(j.iceServers)list.push(j.iceServers)}}
    else if(env.TURN_URLS&&env.TURN_USER&&env.TURN_PASS)list.push({urls:String(env.TURN_URLS).split(',').map(x=>x.trim()).filter(Boolean),username:env.TURN_USER,credential:env.TURN_PASS})}catch{}
  return list}
/* <<< calls */

export async function onRequest(ctx){
  const {request:req,env,params}=ctx,wait=p=>{try{ctx.waitUntil(p)}catch{}};
  if(!env.DB)return fail(500,'The D1 database binding "DB" is missing. See README.');
  try{await ensureSchema(env)}catch(e){try{await ensureSchema(env)}catch(e2){return fail(500,'Database setup failed. See README.')}}
  const p='/'+[].concat(params.path||[]).join('/'),m=req.method;
  try{
    // ---------- public ----------
    if(p==='/board'&&m==='GET'){
      const [mt,kv,ct,ac,mb]=await env.DB.batch([
        env.DB.prepare('SELECT id,title,day,hhmm,place,details,color FROM meetings ORDER BY day,hhmm'),
        env.DB.prepare("SELECT k,v FROM kv WHERE k IN ('rules','notice')"),
        env.DB.prepare('SELECT char_id,member FROM cast_roles'),
        env.DB.prepare('SELECT char_id FROM accounts'),
        env.DB.prepare('SELECT name,score,ts FROM members ORDER BY ts LIMIT 500')]);
      let rules=[],notice='';for(const r of kv.results){if(r.k==='rules'){try{rules=JSON.parse(r.v||'[]')}catch{}}else if(r.k==='notice')notice=r.v||''}
      return J({notice,meetings:mt.results.map(r=>({id:r.id,title:r.title,date:r.day,time:r.hhmm,place:r.place,desc:r.details,color:r.color})),rules,
        cast:Object.fromEntries(ct.results.map(r=>[r.char_id,r.member])),claimed:ac.results.map(r=>r.char_id),members:mb.results})}

    if(p==='/me'&&m==='GET')return J({member:await memberOf(env,req),admin:await isAdmin(env,req)});

    if(p==='/exam'&&m==='POST'){
      const b=await readBody(req),name=String(b?.name||'').trim().slice(0,40);
      if(name.length<2||!Array.isArray(b?.answers)||b.answers.length!==KEY.length)return fail(400,'Invalid submission.');
      const missed=[];let right=0;KEY.forEach((k,i)=>{if(b.answers[i]===k)right++;else missed.push(i)});
      const pass=KEY.length-right<=PASS_MAX_WRONG;
      if(pass)await env.DB.prepare('INSERT OR REPLACE INTO members(id,name,score,ts) VALUES(?,?,?,?)').bind('p-'+norm(name).slice(0,60),name,right,Date.now()).run();
      return J({right,pass,missed,key:pass?KEY:null})}

    // ---------- logins ----------
    if(p==='/login'&&m==='POST'){
      const b=await readBody(req)||{},ch=CHARS[b.char];if(!ch)return fail(400,'Choose your character.');
      const key='m:'+b.char+':'+(req.headers.get('cf-connecting-ip')||'x');
      if(await throttled(env,key))return fail(429,'Too many attempts. Try again in 10 minutes.');
      const role=await env.DB.prepare('SELECT member FROM cast_roles WHERE char_id=?').bind(b.char).first();
      if(!role)return fail(400,'That character has no member assigned yet. Ask the admin to assign it in Who\'s who.');
      if(norm(b.name)!==norm(role.member)){await noteFail(env,key);return fail(401,`That real name doesn't match the member who plays ${ch[0]}.`)}
      const pw=String(b.password||'');if(!pw||pw.length>64)return fail(400,'Enter your password.');
      const acc=await env.DB.prepare('SELECT salt,hash FROM accounts WHERE char_id=?').bind(b.char).first();
      if(!acc){
        if(pw.length<4)return fail(400,'Choose a password of at least 4 characters.');
        const salt=crypto.getRandomValues(new Uint8Array(16));
        try{await env.DB.prepare('INSERT INTO accounts(char_id,member,salt,hash) VALUES(?,?,?,?)').bind(b.char,role.member,b64(salt),b64(await pbkdf2(pw,salt))).run()}
        catch{return fail(409,'Someone just created this password. Try again.')}
      }else if(!eq(await pbkdf2(pw,unb64(acc.salt)),unb64(acc.hash))){await noteFail(env,key);return fail(401,'Wrong password.')}
      await clearFail(env,key);await env.DB.prepare('DELETE FROM sessions WHERE exp<?').bind(Date.now()).run();
      return J({token:await newSession(env,'member',b.char,role.member,MEMBER_TTL),member:{char:b.char,name:role.member}})}

    if(p==='/admin/login'&&m==='POST'){
      if(!env.ADMIN_PASSWORD)return fail(500,'ADMIN_PASSWORD is not set on the server. See README.');
      const b=await readBody(req)||{},key='a:'+(req.headers.get('cf-connecting-ip')||'x');
      if(await throttled(env,key))return fail(429,'Too many attempts. Try again in 10 minutes.');
      if(!eq(await sha(String(b.password||'')),await sha(env.ADMIN_PASSWORD))){await noteFail(env,key);return fail(401,'Wrong password.')}
      await clearFail(env,key);return J({token:await newSession(env,'admin',null,null,ADMIN_TTL)})}

    if(p==='/logout'&&m==='POST'){const b=await readBody(req)||{};
      await dropToken(env,b.which==='admin'?req.headers.get('x-admin'):req.headers.get('x-member'));return J({ok:true})}

    const me=await memberOf(env,req),admin=await isAdmin(env,req),signed=!!me||admin;
    const needAdmin=()=>admin?null:fail(signed?403:401,'Only the admin can edit the board. Use Admin login.','admin');

    // ---------- push notifications ----------
    const site=new URL(req.url).origin;
    if(p==='/push/key'&&m==='GET')return J({key:(await getVapid(env)).pub});
    if(p==='/push/sub'&&m==='POST'){const b=await readBody(req)||{};if(!goodEndpoint(b.endpoint))return fail(400,'Unsupported push service.');
      const n=await env.DB.prepare('SELECT COUNT(*) AS n FROM push_subs').first();
      const has=await env.DB.prepare('SELECT 1 AS x FROM push_subs WHERE endpoint=?').bind(b.endpoint).first();
      if(!has&&n.n>=500)return fail(400,'Too many devices registered.');
      await env.DB.prepare('INSERT OR REPLACE INTO push_subs(endpoint,char_id,ts) VALUES(?,?,?)').bind(b.endpoint,me?me.char:null,Date.now()).run();return J({ok:true})}
    if(p==='/push/unsub'&&m==='POST'){const b=await readBody(req)||{};if(typeof b.endpoint!=='string')return fail(400,'Bad request.');
      await env.DB.batch([env.DB.prepare('DELETE FROM push_subs WHERE endpoint=?').bind(b.endpoint),env.DB.prepare('DELETE FROM pushq WHERE endpoint=?').bind(b.endpoint)]);return J({ok:true})}
    if(p==='/push/peek'&&m==='POST'){const b=await readBody(req)||{};if(typeof b.endpoint!=='string')return fail(400,'Bad request.');
      const rows=(await env.DB.prepare('SELECT id,title,body,tag,tab FROM pushq WHERE endpoint=? ORDER BY id LIMIT 20').bind(b.endpoint).all()).results;
      if(rows.length)await env.DB.prepare(`DELETE FROM pushq WHERE id IN (${rows.map(()=>'?').join(',')})`).bind(...rows.map(r=>r.id)).run();
      if(Math.random()<.05)await env.DB.prepare('DELETE FROM pushq WHERE ts<?').bind(Date.now()-864e5).run();
      return J({items:rows})}

    // ---------- calls (members only) ----------
    if(p.startsWith('/call')){
      if(!me)return fail(401,'Log in to use calls.','session');
      const now=Date.now(),nm=c=>CHARS[c]?.[0]||'Someone';
      if(p==='/call/ice'&&m==='GET')return J({iceServers:await iceServers(env)});
      if(p==='/call/poll'&&m==='GET')return J({incoming:await incomingCall(env,me.char)});
      if(p==='/call'&&m==='POST'){const b=await readBody(req)||{},to=String(b.to||''),kind=b.kind==='video'?'video':'audio',sdp=String(b.sdp||'');
        if(!CHARS[to]||to===me.char)return fail(400,'Pick another member to call.');
        if(!/^v=0/.test(sdp)||sdp.length>16000)return fail(400,'Bad call offer.');
        if(!await env.DB.prepare('SELECT 1 AS x FROM accounts WHERE char_id=?').bind(to).first())return fail(400,'That member has not joined the chat yet.');
        await env.DB.prepare("UPDATE calls SET state='ended',ts=? WHERE (caller=? OR callee=?) AND state IN ('ringing','active') AND ts<?").bind(now,me.char,me.char,now-CALL_STALE).run();
        await env.DB.prepare("UPDATE calls SET state='ended',ts=? WHERE caller=? AND state IN ('ringing','active')").bind(now,me.char).run();
        const busy=await env.DB.prepare("SELECT 1 AS x FROM calls WHERE (callee=? OR caller=?) AND ((state='ringing' AND created>?) OR (state='active' AND ts>?)) LIMIT 1").bind(to,to,now-RING_MS,now-CALL_STALE).first();
        if(busy)return fail(409,`${nm(to)} is busy on another call.`,'busy');
        const id=hex(crypto.getRandomValues(new Uint8Array(12)));
        await env.DB.prepare("INSERT INTO calls(id,caller,callee,kind,state,offer,created,ts) VALUES(?,?,?,?,'ringing',?,?,?)").bind(id,me.char,to,kind,sdp,now,now).run();
        if(Math.random()<.05)await env.DB.prepare('DELETE FROM calls WHERE created<?').bind(now-864e5).run();
        wait(notify(env,site,{title:(kind==='video'?'🎥 ':'📞 ')+nm(me.char)+' is calling',body:'Open the chat to answer.',tag:'call',tab:'chat',cond:'char_id=?',args:[to],ttl:'30'}).catch(()=>{}));
        return J({id})}
      let cm=p.match(/^\/call\/([a-f0-9]{24})(?:\/(answer|end))?$/);
      if(cm){const row=await env.DB.prepare('SELECT * FROM calls WHERE id=?').bind(cm[1]).first();
        if(!row||(row.caller!==me.char&&row.callee!==me.char))return fail(404,'That call is over.');
        const isCaller=row.caller===me.char;let state=row.state;
        if(state==='ringing'&&row.created<now-RING_MS){state='missed';await env.DB.prepare("UPDATE calls SET state='missed',ts=? WHERE id=?").bind(now,row.id).run()}
        if(!cm[2]&&m==='GET'){if(state==='ringing'||state==='active')await env.DB.prepare('UPDATE calls SET ts=? WHERE id=?').bind(now,row.id).run();
          return J({id:row.id,state,kind:row.kind,with:isCaller?row.callee:row.caller,name:nm(isCaller?row.callee:row.caller),offer:isCaller?undefined:row.offer,answer:isCaller?row.answer:undefined})}
        if(cm[2]==='answer'&&m==='POST'){if(isCaller)return fail(403,'Only the person being called can answer.');
          if(state!=='ringing')return fail(409,'That call is no longer ringing.');
          const b=await readBody(req)||{},sdp=String(b.sdp||'');if(!/^v=0/.test(sdp)||sdp.length>16000)return fail(400,'Bad call answer.');
          await env.DB.prepare("UPDATE calls SET state='active',answer=?,ts=? WHERE id=? AND state='ringing'").bind(sdp,now,row.id).run();return J({ok:true})}
        if(cm[2]==='end'&&m==='POST'){if(state==='ringing'||state==='active'){
            const why=state==='ringing'?(isCaller?'cancelled':'declined'):'ended';
            await env.DB.prepare("UPDATE calls SET state=?,ts=? WHERE id=?").bind(why,now,row.id).run()}
          return J({ok:true})}}
      return fail(404,'Not found.')}

    // ---------- meetings & rules (admin only) ----------
    let mm;
    if((mm=p.match(/^\/meetings\/([a-z0-9]{1,20})$/))){
      const bad=needAdmin();if(bad)return bad;
      if(m==='DELETE'){await env.DB.prepare('DELETE FROM meetings WHERE id=?').bind(mm[1]).run();return J({ok:true})}
      if(m==='PUT'){const b=await readBody(req)||{},t=String(b.title||'').trim().slice(0,60),pl=String(b.place||'').trim().slice(0,80),d=String(b.desc||'').trim().slice(0,160);
        if(!t||!/^\d{4}-\d{2}-\d{2}$/.test(b.date||'')||!/^\d{2}:\d{2}$/.test(b.time||'00:00'))return fail(400,'Title and a valid date are required.');
        const cnt=await env.DB.prepare('SELECT COUNT(*) AS n FROM meetings').first();
        const exists=await env.DB.prepare('SELECT 1 AS x FROM meetings WHERE id=?').bind(mm[1]).first();
        if(!exists&&cnt.n>=300)return fail(400,'Too many meetings. Delete old ones first.');
        await env.DB.prepare('INSERT OR REPLACE INTO meetings(id,title,day,hhmm,place,details,color) VALUES(?,?,?,?,?,?,?)')
          .bind(mm[1],t,b.date,b.time||'00:00',pl,d,COLORS.includes(b.color)?b.color:'Yellow').run();
        wait(notify(env,site,{title:exists?'📅 Meeting updated':'📅 New meeting',body:`${t} · ${b.date} ${b.time||''}${pl?' · '+pl:''}`,tag:'mtg-'+mm[1],tab:'board'}).catch(()=>{}));return J({ok:true})}}
    if(p==='/notice'&&m==='PUT'){const bad=needAdmin();if(bad)return bad;
      const b=await readBody(req)||{};const t=String(b.text??'').trim().slice(0,500);
      if(t){await env.DB.prepare("INSERT OR REPLACE INTO kv(k,v) VALUES('notice',?)").bind(t).run();
        wait(notify(env,site,{title:'📣 Announcement',body:t,tag:'notice',tab:'board'}).catch(()=>{}))}
      else await env.DB.prepare("DELETE FROM kv WHERE k='notice'").run();return J({ok:true})}
    if(p==='/rules'&&m==='PUT'){const bad=needAdmin();if(bad)return bad;
      const b=await readBody(req)||{};if(!Array.isArray(b.items))return fail(400,'Invalid rules.');
      const items=b.items.map(x=>String(x).trim().slice(0,200)).filter(Boolean).slice(0,30);
      await env.DB.prepare("INSERT OR REPLACE INTO kv(k,v) VALUES('rules',?)").bind(JSON.stringify(items)).run();return J({ok:true})}

    // ---------- cast (admin only) ----------
    if((mm=p.match(/^\/cast\/([a-z-]+)(\/reset)?$/))&&CHARS[mm[1]]){
      if(!admin)return fail(admin===false&&signed?403:401,'Only the admin can do that. Use Admin login.','admin');
      const id=mm[1],wipe=()=>env.DB.batch([env.DB.prepare('DELETE FROM accounts WHERE char_id=?').bind(id),env.DB.prepare("DELETE FROM sessions WHERE char_id=? AND kind='member'").bind(id)]);
      if(mm[2]&&m==='POST'){await wipe();return J({ok:true})}
      if(m==='DELETE'){await env.DB.prepare('DELETE FROM cast_roles WHERE char_id=?').bind(id).run();await wipe();return J({ok:true})}
      if(m==='PUT'){const b=await readBody(req)||{},who=String(b.member||'').trim().slice(0,40);if(!who)return fail(400,'Enter a name.');
        await env.DB.prepare('INSERT OR REPLACE INTO cast_roles(char_id,member) VALUES(?,?)').bind(id,who).run();await wipe();return J({ok:true})}}

    // ---------- files (logged-in members only) ----------
    if(p==='/files'&&m==='POST'){
      if(!me)return fail(401,'Log in to upload files.','session');
      if(parseInt(req.headers.get('content-length')||'0',10)>MAX_B64+200)return fail(413,'File is too large (max 1.2 MB).');
      const b64=(await req.text()).trim();
      if(b64.length<4||b64.length>MAX_B64||b64.length%4||!/^[A-Za-z0-9+/]+={0,2}$/.test(b64))return fail(400,'Invalid file data.');
      const size=b64.length/4*3-(b64.endsWith('==')?2:b64.endsWith('=')?1:0);
      if(size>MAX_RAW)return fail(413,'File is too large (max 1.2 MB).');
      const head=atob(b64.slice(0,24)),sp=new URL(req.url).searchParams;
      // the server decides what is an image by its first bytes; everything else is a plain download
      const mime=head.startsWith('\x89PNG')?'image/png':(head.charCodeAt(0)===255&&head.charCodeAt(1)===216)?'image/jpeg':head.startsWith('GIF8')?'image/gif':(head.slice(0,4)==='RIFF'&&head.slice(8,12)==='WEBP')?'image/webp':'application/octet-stream';
      const name=String(sp.get('name')||'file').replace(/[\\/\x00-\x1f<>:"|?*]/g,'').trim().slice(0,100)||'file';
      const img=mime.startsWith('image/'),dim=k=>{const n=parseInt(sp.get(k)||'0',10);return img&&n>0&&n<=10000?n:0};
      const used=await env.DB.prepare('SELECT COALESCE(SUM(size),0) AS n FROM files').first();   // keep room in the free 500 MB database so chat never stops working
      if(used.n+size>MAX_FILES_TOTAL)return fail(507,'The shared file storage is full, so new uploads are paused. Messages still work. Ask the admin.');
      const id=hex(crypto.getRandomValues(new Uint8Array(12))),now=Date.now(),w=dim('w'),h=dim('h');
      await env.DB.batch([
        env.DB.prepare('INSERT INTO files(id,char_id,name,mime,size,w,h,data,ts) VALUES(?,?,?,?,?,?,?,?,?)').bind(id,me.char,name,mime,size,w,h,b64,now),
        env.DB.prepare('DELETE FROM files WHERE ts<? AND id NOT IN (SELECT file_id FROM chat WHERE file_id IS NOT NULL)').bind(now-36e5)]);
      return J({id,name,mime,size,w,h})}
    if((mm=p.match(/^\/files\/([a-f0-9]{24})$/))&&m==='GET'){
      if(!me)return fail(401,'Log in to view files.','session');
      const f=await env.DB.prepare('SELECT name,mime,size,w,h,data FROM files WHERE id=?').bind(mm[1]).first();
      return f?J(f):fail(404,'That file is no longer available.')}

    // ---------- chat (logged-in members only) ----------
    if(p==='/chat'&&m==='GET'){
      if(!me)return fail(401,'Log in to join the chat.','session');
      const sp=new URL(req.url).searchParams,peer=CHARS[sp.get('with')]&&sp.get('with')!==me.char?sp.get('with'):null,before=parseInt(sp.get('before')||'0',10)||0,after=parseInt(sp.get('after')||'0',10)||0,since=parseInt(sp.get('since')||'0',10)||0,now=Date.now();
      const COLS='c.id,c.char_id,c.name,c.real_name,c.house,c.body,c.ts,c.nonce,c.deleted,c.file_id,c.reply_to,f.name AS fname,f.mime AS fmime,f.size AS fsize,f.w AS fw,f.h AS fh,r.name AS rname,r.body AS rbody,r.deleted AS rdel,r.file_id AS rfile';
      const JOIN='LEFT JOIN files f ON f.id=c.file_id LEFT JOIN chat r ON r.id=c.reply_to';
      // which conversation: the common room (to_char IS NULL) or a private thread with one member
      const TH=peer?'((c.char_id=? AND c.to_char=?) OR (c.char_id=? AND c.to_char=?))':'c.to_char IS NULL',THA=peer?[me.char,peer,peer,me.char]:[];
      const THR=peer?'((char_id=? AND to_char=?) OR (char_id=? AND to_char=?))':'to_char IS NULL';
      const fresh=before>0?await env.DB.prepare(`SELECT ${COLS} FROM (SELECT * FROM chat WHERE id<? AND ${THR} ORDER BY id DESC LIMIT 100) c ${JOIN} ORDER BY c.id`).bind(before,...THA).all()
        :after>0?await env.DB.prepare(`SELECT ${COLS} FROM chat c ${JOIN} WHERE c.id>? AND ${TH} ORDER BY c.id LIMIT 200`).bind(after,...THA).all()
        :await env.DB.prepare(`SELECT ${COLS} FROM (SELECT * FROM chat WHERE ${THR} ORDER BY id DESC LIMIT 150) c ${JOIN} ORDER BY c.id`).bind(...THA).all();
      let older=false;if(after===0&&fresh.results.length)older=!!await env.DB.prepare(`SELECT 1 AS x FROM chat WHERE id<? AND ${THR} LIMIT 1`).bind(fresh.results[0].id,...THA).first();
      const chg=after>0&&since>0?await env.DB.prepare(`SELECT ${COLS} FROM chat c ${JOIN} WHERE c.id<=? AND c.upd>? AND ${TH} ORDER BY c.id LIMIT 100`).bind(after,since,...THA).all():{results:[]};
      const all=[...fresh.results,...chg.results],rx={};
      if(all.length){const ids=all.map(r=>r.id),rr=await env.DB.prepare('SELECT msg_id,emoji,char_id FROM reactions WHERE msg_id>=? AND msg_id<=?').bind(Math.min(...ids),Math.max(...ids)).all();
        for(const x of rr.results)((rx[x.msg_id]??={})[x.emoji]??=[]).push(x.char_id)}
      const shape=r=>({id:r.id,cid:r.char_id,name:r.name,real:r.real_name,house:r.house,ts:r.ts,nonce:r.nonce||null,deleted:!!r.deleted,text:r.deleted?'':r.body,
        file:r.deleted||!r.file_id?null:(r.fname?{id:r.file_id,name:r.fname,mime:r.fmime,size:r.fsize,w:r.fw,h:r.fh}:{id:r.file_id,gone:true}),
        reply:r.reply_to?{id:r.reply_to,name:r.rname||'',text:r.rdel?'':String(r.rbody||'').slice(0,80),deleted:!!r.rdel||!r.rname,file:!!r.rfile}:null,
        reactions:r.deleted?{}:(rx[r.id]||{})});
      const dm=await env.DB.prepare('SELECT char_id AS p,MAX(id) AS id FROM chat WHERE to_char=? GROUP BY char_id').bind(me.char).all();
      return J({messages:fresh.results.map(shape),changed:chg.results.map(shape),older,now,dms:Object.fromEntries(dm.results.map(r=>[r.p,r.id])),incoming:await incomingCall(env,me.char)})}

    if(p==='/chat'&&m==='POST'){
      if(!me)return fail(401,'Log in to join the chat.','session');
      const b=await readBody(req)||{},text=String(b.text||'').trim().slice(0,500);let fileId=null,replyTo=null;
      if(b.fileId){fileId=String(b.fileId);
        if(!await env.DB.prepare('SELECT 1 AS x FROM files WHERE id=? AND char_id=?').bind(fileId,me.char).first())return fail(400,'That upload expired. Attach the file again.');
        if(await env.DB.prepare('SELECT 1 AS x FROM chat WHERE file_id=?').bind(fileId).first())return fail(400,'That file was already sent.')}
      if(!text&&!fileId)return fail(400,'Write a message first.');
      let to=null;if(b.to){to=String(b.to);if(!CHARS[to]||to===me.char)return fail(400,'Pick another member.');
        if(!await env.DB.prepare('SELECT 1 AS x FROM accounts WHERE char_id=?').bind(to).first())return fail(400,'That member has not joined the chat yet.')}
      const rid=parseInt(b.replyTo,10);if(rid>0){const rr=await env.DB.prepare('SELECT char_id,to_char FROM chat WHERE id=?').bind(rid).first();
        if(rr&&(to?((rr.char_id===me.char&&rr.to_char===to)||(rr.char_id===to&&rr.to_char===me.char)):rr.to_char===null))replyTo=rid}
      const nonce=/^[a-z0-9]{6,40}$/.test(String(b.nonce||''))?String(b.nonce):null,ch=CHARS[me.char],ts=Date.now();
      const r=await env.DB.prepare('INSERT INTO chat(char_id,name,real_name,house,body,ts,file_id,reply_to,nonce,deleted,upd,to_char) VALUES(?,?,?,?,?,?,?,?,?,0,?,?)').bind(me.char,ch[0],me.name,ch[1],text,ts,fileId,replyTo,nonce,ts,to).run();
      const last=r.meta?.last_row_id;
      wait(notify(env,site,to?{title:'✉️ '+ch[0],body:text||'📎 Sent a file',tag:'dm-'+me.char,tab:'chat',cond:'char_id=?',args:[to]}
        :{title:ch[0],body:text||'📎 Sent a file',tag:'chat',tab:'chat',cond:'char_id IS NOT NULL AND char_id<>?',args:[me.char]}).catch(()=>{}));
      return J({id:last,ts})}

    if((mm=p.match(/^\/chat\/(\d{1,12})\/react$/))&&m==='POST'){
      if(!me)return fail(401,'Log in to join the chat.','session');
      const id=+mm[1],b=await readBody(req)||{};if(!RX.includes(b.emoji))return fail(400,'Unknown reaction.');
      const row=await env.DB.prepare('SELECT deleted,char_id,to_char FROM chat WHERE id=?').bind(id).first();if(!row||row.deleted||(row.to_char&&row.to_char!==me.char&&row.char_id!==me.char))return fail(404,'That message is gone.');
      const had=await env.DB.prepare('SELECT 1 AS x FROM reactions WHERE msg_id=? AND char_id=? AND emoji=?').bind(id,me.char,b.emoji).first();
      await env.DB.batch([had?env.DB.prepare('DELETE FROM reactions WHERE msg_id=? AND char_id=? AND emoji=?').bind(id,me.char,b.emoji)
        :env.DB.prepare('INSERT INTO reactions(msg_id,char_id,emoji) VALUES(?,?,?)').bind(id,me.char,b.emoji),
        env.DB.prepare('UPDATE chat SET upd=? WHERE id=?').bind(Date.now(),id)]);
      return J({ok:true,on:!had})}

    if((mm=p.match(/^\/chat\/(\d{1,12})$/))&&m==='DELETE'){
      if(!me&&!admin)return fail(401,'Log in first.','session');
      const id=+mm[1],row=await env.DB.prepare('SELECT char_id,file_id FROM chat WHERE id=?').bind(id).first();if(!row)return J({ok:true});
      if(!admin&&(!me||row.char_id!==me.char))return fail(403,'You can only delete your own messages.');
      await env.DB.batch([env.DB.prepare("UPDATE chat SET body='',file_id=NULL,deleted=1,upd=? WHERE id=?").bind(Date.now(),id),
        env.DB.prepare('DELETE FROM reactions WHERE msg_id=?').bind(id),env.DB.prepare('DELETE FROM files WHERE id=?').bind(row.file_id)]);
      return J({ok:true})}

    return fail(404,'Not found.');
  }catch(e){return fail(500,'Server error. Please try again.')}
}
