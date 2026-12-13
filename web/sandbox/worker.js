'use strict';
// 纯 JS 的 AES(ECB/CBC) + RSA(NoPadding)，补 LX utils.crypto 缺的两个同步方法。
// 单独文件便于用 NIST 向量自测，再内联进 worker。
'use strict';

const gmulPre = (a, b) => {
  let p = 0;
  for (let i = 0; i < 8; i++) {
    if (b & 1) p ^= a;
    const hi = a & 0x80; a = (a << 1) & 255; if (hi) a ^= 0x1b;
    b >>= 1;
  }
  return p;
};
const SBOX = (() => {
  // 标准构造：GF(2^8) 乘法逆元 + 仿射变换（rotl 为 8 位循环左移）。
  const inv = new Uint8Array(256);
  for (let i = 1; i < 256; i++) for (let j = 1; j < 256; j++) if (gmulPre(i, j) === 1) { inv[i] = j; break; }
  const rotl = (x, n) => ((x << n) | (x >>> (8 - n))) & 255;
  const s = new Uint8Array(256);
  for (let i = 0; i < 256; i++) {
    const x = inv[i];
    s[i] = (x ^ rotl(x, 1) ^ rotl(x, 2) ^ rotl(x, 3) ^ rotl(x, 4) ^ 0x63) & 255;
  }
  return s;
})();

const INV_SBOX = (() => {
  const inv = new Uint8Array(256);
  for (let i = 0; i < 256; i++) inv[SBOX[i]] = i;
  return inv;
})();

const gmul = (a, b) => {
  let p = 0;
  for (let i = 0; i < 8; i++) {
    if (b & 1) p ^= a;
    const hi = a & 0x80;
    a = (a << 1) & 255;
    if (hi) a ^= 0x1b;
    b >>= 1;
  }
  return p;
};

function expandKey(key) {
  const nk = key.length / 4, nr = nk + 6;
  const w = new Uint8Array((nr + 1) * 16);
  w.set(key);
  let rcon = 1;
  for (let i = nk; i < 4 * (nr + 1); i++) {
    let t = [w[(i - 1) * 4], w[(i - 1) * 4 + 1], w[(i - 1) * 4 + 2], w[(i - 1) * 4 + 3]];
    if (i % nk === 0) {
      t = [t[1], t[2], t[3], t[0]];
      t[0] = SBOX[t[0]]; t[1] = SBOX[t[1]]; t[2] = SBOX[t[2]]; t[3] = SBOX[t[3]];
      t[0] ^= rcon;
      rcon = gmul(rcon, 2);
    } else if (nk > 6 && i % nk === 4) {
      t = t.map(v => SBOX[v]);
    }
    for (let k = 0; k < 4; k++) w[i * 4 + k] = w[(i - nk) * 4 + k] ^ t[k];
  }
  return { w, nr };
}

function encryptBlock(state, ks) {
  const { w, nr } = ks;
  const add = (r) => { for (let i = 0; i < 16; i++) state[i] ^= w[r * 16 + i]; };
  add(0);
  for (let round = 1; round <= nr; round++) {
    for (let i = 0; i < 16; i++) state[i] = SBOX[state[i]];
    // ShiftRows
    const t = state.slice();
    state[1] = t[5]; state[5] = t[9]; state[9] = t[13]; state[13] = t[1];
    state[2] = t[10]; state[6] = t[14]; state[10] = t[2]; state[14] = t[6];
    state[3] = t[15]; state[7] = t[3]; state[11] = t[7]; state[15] = t[11];
    if (round !== nr) {
      for (let c = 0; c < 4; c++) {
        const a0 = state[c * 4], a1 = state[c * 4 + 1], a2 = state[c * 4 + 2], a3 = state[c * 4 + 3];
        state[c * 4] = gmul(a0, 2) ^ gmul(a1, 3) ^ a2 ^ a3;
        state[c * 4 + 1] = a0 ^ gmul(a1, 2) ^ gmul(a2, 3) ^ a3;
        state[c * 4 + 2] = a0 ^ a1 ^ gmul(a2, 2) ^ gmul(a3, 3);
        state[c * 4 + 3] = gmul(a0, 3) ^ a1 ^ a2 ^ gmul(a3, 2);
      }
    }
    add(round);
  }
  return state;
}

function decryptBlock(state, ks) {
  const { w, nr } = ks;
  const add = (r) => { for (let i = 0; i < 16; i++) state[i] ^= w[r * 16 + i]; };
  add(nr);
  for (let round = nr - 1; round >= 0; round--) {
    // InvShiftRows
    const t = state.slice();
    state[1] = t[13]; state[5] = t[1]; state[9] = t[5]; state[13] = t[9];
    state[2] = t[10]; state[6] = t[14]; state[10] = t[2]; state[14] = t[6];
    state[3] = t[7]; state[7] = t[11]; state[11] = t[15]; state[15] = t[3];
    for (let i = 0; i < 16; i++) state[i] = INV_SBOX[state[i]];
    add(round);
    if (round !== 0) {
      for (let c = 0; c < 4; c++) {
        const a0 = state[c * 4], a1 = state[c * 4 + 1], a2 = state[c * 4 + 2], a3 = state[c * 4 + 3];
        state[c * 4] = gmul(a0, 14) ^ gmul(a1, 11) ^ gmul(a2, 13) ^ gmul(a3, 9);
        state[c * 4 + 1] = gmul(a0, 9) ^ gmul(a1, 14) ^ gmul(a2, 11) ^ gmul(a3, 13);
        state[c * 4 + 2] = gmul(a0, 13) ^ gmul(a1, 9) ^ gmul(a2, 14) ^ gmul(a3, 11);
        state[c * 4 + 3] = gmul(a0, 11) ^ gmul(a1, 13) ^ gmul(a2, 9) ^ gmul(a3, 14);
      }
    }
  }
  return state;
}

const toBytes = v => {
  if (v instanceof Uint8Array) return v;
  if (typeof v === 'string') return new TextEncoder().encode(v);
  if (Array.isArray(v)) return Uint8Array.from(v);
  if (v && v.type === 'Buffer' && Array.isArray(v.data)) return Uint8Array.from(v.data);
  return new TextEncoder().encode(String(v ?? ''));
};

function aesCipher(data, key, { decrypt = false, iv = null, pad = true } = {}) {
  const ks = expandKey(toBytes(key));
  let input = toBytes(data);
  if (!decrypt && pad && input.length % 16) {
    const n = 16 - (input.length % 16);
    const padded = new Uint8Array(input.length + n);
    padded.set(input); padded.fill(n, input.length);
    input = padded;
  }
  const block = 16;
  const out0 = (() => {
  if (!iv) {
    if (input.length % block) throw Error('AES-ECB 数据长度必须是 16 的倍数');
    const out = new Uint8Array(input.length);
    for (let i = 0; i < input.length; i += block) {
      const b = input.slice(i, i + block);
      const r = decrypt ? decryptBlock(Uint8Array.from(b), ks) : encryptBlock(Uint8Array.from(b), ks);
      out.set(r, i);
    }
    return out;
  }
  const ivb = toBytes(iv);
  if (ivb.length !== block) throw Error('AES-CBC 的 IV 必须是 16 字节');
  if (input.length % block) throw Error('AES-CBC 数据长度必须是 16 的倍数');
  const out = new Uint8Array(input.length);
  let prev = Uint8Array.from(ivb);
  for (let i = 0; i < input.length; i += block) {
    const b = Uint8Array.from(input.slice(i, i + block));
    if (decrypt) {
      const r = decryptBlock(b, ks);
      for (let k = 0; k < block; k++) out[i + k] = r[k] ^ prev[k];
      prev = Uint8Array.from(input.slice(i, i + block));
    } else {
      for (let k = 0; k < block; k++) b[k] ^= prev[k];
      const r = encryptBlock(b, ks);
      out.set(r, i);
      prev = Uint8Array.from(r);
    }
  }
  return out;
  })();
  if (decrypt && pad && out0.length) {
    const n = out0[out0.length - 1];
    if (n > 0 && n <= 16 && n <= out0.length) return out0.slice(0, out0.length - n);
  }
  return out0;
}

// ---- RSA (PKCS#1 v1.5 公钥, NoPadding) ----
function derParse(bytes, offset) {
  const len = bytes[offset + 1];
  let start = offset + 2, size = len;
  if (len & 0x80) {
    const n = len & 0x7f;
    size = 0;
    for (let i = 0; i < n; i++) size = (size << 8) | bytes[offset + 2 + i];
    start = offset + 2 + n;
  }
  return { tag: bytes[offset], start, size, end: start + size };
}

const stripLeadingZeros = b => { let i = 0; while (i < b.length - 1 && b[i] === 0) i++; return b.slice(i); };

const bytesToBigInt = b => { let v = 0n; for (const x of b) v = (v << 8n) | BigInt(x); return v; };
const bigIntToBytes = (v, len) => {
  const out = new Uint8Array(len);
  for (let i = len - 1; i >= 0; i--) { out[i] = Number(v & 255n); v >>= 8n; }
  return out;
};
const modPow = (base, exp, mod) => {
  let r = 1n, b = base % mod;
  while (exp > 0n) { if (exp & 1n) r = (r * b) % mod; b = (b * b) % mod; exp >>= 1n; }
  return r;
};

function publicKeyBytes(key) {
  if (key instanceof Uint8Array) return key;
  const text = String(key ?? '').trim();
  const body = text.replace(/-----[^-]+-----/g, '').replace(/\s+/g, '');
  if (!body) throw Error('RSA 公钥为空');
  const bin = atob(body);
  return Uint8Array.from(bin, c => c.charCodeAt(0));
}

function rsaEncryptNoPadding(data, key) {
  let der = publicKeyBytes(key);
  // 可能是 SubjectPublicKeyInfo（含算法标识），取出里面的 RSAPublicKey。
  let seq = derParse(der, 0);
  if (seq.tag !== 0x30) throw Error('RSA 公钥格式无法识别');
  let inner = der;
  if (derParse(der, seq.start).tag === 0x30) {
    // 跳过 AlgorithmIdentifier
    const alg = derParse(der, seq.start);
    const after = derParse(der, alg.end);
    if (after.tag === 0x03) inner = Uint8Array.from(der.slice(after.start + 1, after.end));
  }
  const top = derParse(inner, 0);
  let p = top.start;
  const nNode = derParse(inner, p);
  const nBytes = stripLeadingZeros(Uint8Array.from(inner.slice(nNode.start, nNode.end)));
  p = nNode.end;
  const eNode = derParse(inner, p);
  const eBytes = stripLeadingZeros(Uint8Array.from(inner.slice(eNode.start, eNode.end)));
  const n = bytesToBigInt(nBytes), e = bytesToBigInt(eBytes);
  const k = nBytes.length;
  const msg = toBytes(data);
  if (msg.length > k) throw Error('RSA 明文超过模长');
  const padded = new Uint8Array(k);
  padded.set(msg, k - msg.length); // 左补齐
  const m = bytesToBigInt(padded);
  return bigIntToBytes(modPow(m, e, n), k);
}


const pending=new Map();
const send=self.postMessage.bind(self);
const pack=JSON.stringify.bind(JSON);
let serial=0, started=false;
const bounded=(s,n)=>typeof s==='string'?s.trim().slice(0,n):'';
const errorText=e=>bounded(e?.message||String(e),220)||'音源脚本执行失败。';
// Only transport headers a music API needs; credential headers are dropped, never forwarded.
const SAFE_HEADERS=['user-agent','referer','origin','accept','accept-language','content-type','range','accept-encoding'];
const safeHeaders=input=>{
  const out={};
  for(const [key,value] of Object.entries(input||{})){
    const name=String(key).toLowerCase();
    if(typeof value!=='string'||!value||value.length>8192||/[\r\n]/.test(value))continue;
    // Music APIs often send a custom client header; anything credential-shaped is dropped.
    // 脚本用 X-Token / X-Client 做自己的鉴权，必须透传；cookie 与 authorization 仍然丢弃。
    // 脚本自己的 x-* 鉴权头必须透传（x-request-key 之类），只拦真正的账号凭据。
    const credential=/^(?:cookie|authorization|proxy-authorization)$/.test(name)||/(?:^|-)(?:cookie|session|password|secret)$/.test(name);
    const allowed=(name==='cookie')||(!credential&&(SAFE_HEADERS.includes(name)||name.startsWith('x-')));
    if(!allowed)continue;
    out[name]=value;
  }
  return out;
};
function http(address,options={}) {
  const method=String(options.method||'GET').toUpperCase();
  if(method!=='GET'&&method!=='POST'&&method!=='HEAD')return Promise.reject(Error('音源脚本只支持 GET、POST 或 HEAD。'));
  if(options.auth||options.authToken)return Promise.reject(Error('音源脚本不能携带账号凭据。'));
  const url=new URL(address);
  if(options.params) for(const [key,value] of Object.entries(options.params)) if(value!=null) url.searchParams.append(key,String(value));
  let body='';
  // eapi 一类接口用 form 传参，JSON 化会被服务端判非法，这里按 urlencoded 序列化。
  const isForm=options.form!==undefined&&options.form!==null;
  const raw=isForm?options.form:(options.body===undefined?options.data:options.body);
  if(raw!==undefined&&raw!==null){
    if(typeof raw==='string')body=raw;
    else if(raw instanceof URLSearchParams)body=raw.toString();
    else if(isForm)body=new URLSearchParams(raw).toString();
    else body=JSON.stringify(raw);
    if(body.length>65536)return Promise.reject(Error('音源请求体过大。'));
  }
  const key=++serial;
  return new Promise((resolve,reject)=>{
    const timer=typeof setTimeout==='function'&&options.timeout>0?setTimeout(()=>{pending.delete(key);reject(Object.assign(Error('音源请求超时。'),{code:'ECONNABORTED'}));},options.timeout):null;
    pending.set(key,{resolve,reject,timer});
    let msg;
    try{
      msg=pack({type:'http',url:url.href,key,method,headers:safeHeaders(options.headers),body,timeout:options.timeout||20000,binary:!!options.binary});
    }catch(e){
      // 这里抛错会被 lx.request 的 cb(e) 吞掉，脚本只会静默等超时，必须留痕。
      try{relay('log')('http build fail '+key+': '+(e&&e.message));}catch{}
      pending.delete(key);reject(e);return;
    }
    try{
      send(msg);
      try{relay('log')('http sent key='+key+' '+method+' '+url.host);}catch{}
    }catch(e){
      try{relay('log')('http send fail '+key+': '+(e&&e.message));}catch{}
      pending.delete(key);reject(e);
    }
  });
}
function realAxios(base){
  if(!base||typeof base.create!=='function')throw Error('MusicFree axios 未加载。');
  const adapter=async config=>{
    const url=base.getUri(config);
    const rawHeaders=config.headers?.toJSON?config.headers.toJSON(true):config.headers;
    const binary=config.responseType==='arraybuffer'||config.responseType==='blob';
    const r=await http(url,{method:config.method||'GET',headers:rawHeaders,body:config.data,timeout:config.timeout,binary});
    let data=r.text;
    if(config.responseType==='arraybuffer')data=r.buffer;
    else if(config.responseType==='blob')data=new Blob([r.buffer],{type:r.contentType});
    const response={data,status:r.status,statusText:r.statusText||'',headers:r.headers,config,request:{responseURL:r.url||url}};
    if(!config.validateStatus||config.validateStatus(r.status))return response;
    throw new base.AxiosError('Request failed with status code '+r.status,r.status>=500?'ERR_BAD_RESPONSE':'ERR_BAD_REQUEST',config,response.request,response);
  };
  const instance=base.create({timeout:2000,adapter});
  for(const key of Object.keys(base))if(!(key in instance))instance[key]=base[key];
  instance.default=instance;
  return instance;
}
const qs={stringify:obj=>new URLSearchParams(obj).toString(),parse:value=>Object.fromEntries(new URLSearchParams(value))};
qs.default=qs;
const requireModule=name=>{
  if(!globalThis.MFLibs&&typeof importScripts==='function')importScripts('mf-libs.js');
  const libs=globalThis.MFLibs||{};
  if(name==='axios'){if(!globalThis.MFAxios)globalThis.MFAxios=realAxios(libs.axios);return globalThis.MFAxios;}
  if(name==='@react-native-cookies/cookies')return {get:()=>undefined,set:()=>undefined,flush:()=>undefined};
  if(name==='qs')return libs.qs||qs;
  if(name==='crypto-js'){if(libs.CryptoJS)return libs.CryptoJS;if(!globalThis.CryptoJS&&typeof importScripts==='function')importScripts('crypto-js.js');return globalThis.CryptoJS;}
  if(name==='he'){if(libs.he)return libs.he;if(!globalThis.he&&typeof importScripts==='function')importScripts('he.js');return globalThis.he;}
  if(name==='dayjs')return libs.dayjs;
  if(name==='big-integer')return libs.bigInt;
  if(name==='cheerio')return libs.cheerio;
  throw Error(`暂不支持脚本依赖 ${bounded(name,48)}。`);
};
function pluginRows(rows,platform,max){
  let size=0;const out=[];
  for(const row of Array.isArray(rows)?rows:[]){
    if(!row||typeof row!=='object'||Array.isArray(row)||!bounded(row.title||row.name,160))continue;
    if(!(typeof row.id==='string'&&row.id.trim())&&!Number.isFinite(row.id))continue;
    const item={...row,id:String(row.id),platform};
    const length=pack(item).length;
    if(size+length>1700000)throw Error('插件结果超过读取上限。');
    size+=length;out.push(item);
    if(out.length>=max)break;
  }
  return out;
}
function audio(result) {
  if(typeof result==='string')return {url:result,headers:{}};
  if(result && typeof result.url==='string') {
    const headers=safeHeaders(result.headers);
    if(result.userAgent)Object.assign(headers,safeHeaders({'user-agent':result.userAgent}));
    const source={url:result.url,headers};
    if(typeof result.cek==='string'&&result.cek.length<=32)source.cek=result.cek;
    return source;
  }
  throw Error('音源没有返回可播放链接。');
}
const lyric=x=>({text:bounded(typeof x==='string'?x:x?.rawLrc||x?.lyric||x?.lrc,90000),translation:bounded(x?.translation||x?.tlyric,90000)});
async function execute(job) {
  if(job.mode!=='lx'&&job.mode!=='musicfree')throw Error('此执行环境只支持已确认的音源插件。');
  const args=job.args||{}, module={exports:{}};
  // lx-music-desktop 的 lx.utils.crypto.md5；带签名校验的音源离开它就直接抛错。
  function md5(input){
    const s=[7,12,17,22,7,12,17,22,7,12,17,22,7,12,17,22,5,9,14,20,5,9,14,20,5,9,14,20,5,9,14,20,4,11,16,23,4,11,16,23,4,11,16,23,4,11,16,23,6,10,15,21,6,10,15,21,6,10,15,21,6,10,15,21];
    // 标准 K 表必须写死：用 Math.sin 现算在 JS 里会有 ±1 的浮点误差，空串恰好对、非空就错。
    const K=[0xd76aa478,0xe8c7b756,0x242070db,0xc1bdceee,0xf57c0faf,0x4787c62a,0xa8304613,0xfd469501,
      0x698098d8,0x8b44f7af,0xffff5bb1,0x895cd7be,0x6b901122,0xfd987193,0xa679438e,0x49b40821,
      0xf61e2562,0xc040b340,0x265e5a51,0xe9b6c7aa,0xd62f105d,0x02441453,0xd8a1e681,0xe7d3fbc8,
      0x21e1cde6,0xc33707d6,0xf4d50d87,0x455a14ed,0xa9e3e905,0xfcefa3f8,0x676f02d9,0x8d2a4c8a,
      0xfffa3942,0x8771f681,0x6d9d6122,0xfde5380c,0xa4beea44,0x4bdecfa9,0xf6bb4b60,0xbebfbc70,
      0x289b7ec6,0xeaa127fa,0xd4ef3085,0x04881d05,0xd9d4d039,0xe6db99e5,0x1fa27cf8,0xc4ac5665,
      0xf4292244,0x432aff97,0xab9423a7,0xfc93a039,0x655b59c3,0x8f0ccc92,0xffeff47d,0x85845dd1,
      0x6fa87e4f,0xfe2ce6e0,0xa3014314,0x4e0811a1,0xf7537e82,0xbd3af235,0x2ad7d2bb,0xeb86d391];
    const bytes=[];for(const ch of new TextEncoder().encode(String(input)))bytes.push(ch);
    const bitLen=bytes.length*8;
    bytes.push(0x80);while(bytes.length%64!==56)bytes.push(0);
    // 长度字段不能用 >>> (8*i)：JS 的移位量按 32 取模，i>=4 时会重复低字节（空串恰好为 0 才没暴露）。
    for(let i=0;i<8;i++)bytes.push(Math.floor(bitLen/(2**(8*i)))&0xff);
    let a0=0x67452301,b0=0xefcdab89,c0=0x98badcfe,d0=0x10325476;
    for(let off=0;off<bytes.length;off+=64){
      const M=[];for(let i=0;i<16;i++)M.push(bytes[off+i*4]|(bytes[off+i*4+1]<<8)|(bytes[off+i*4+2]<<16)|(bytes[off+i*4+3]<<24));
      let A=a0,B=b0,C=c0,D=d0;
      for(let i=0;i<64;i++){
        let F,g;
        if(i<16){F=(B&C)|(~B&D);g=i;}
        else if(i<32){F=(D&B)|(~D&C);g=(5*i+1)%16;}
        else if(i<48){F=B^C^D;g=(3*i+5)%16;}
        else{F=C^(B|~D);g=(7*i)%16;}
        const tmp=D;D=C;C=B;
        const x=(A+F+K[i]+M[g])|0;
        B=(B+((x<<s[i])|(x>>>(32-s[i]))))|0;
        A=tmp;
      }
      a0=(a0+A)|0;b0=(b0+B)|0;c0=(c0+C)|0;d0=(d0+D)|0;
    }
    return [a0,b0,c0,d0].map(v=>{let h='';for(let i=0;i<4;i++)h+=((v>>>(i*8))&0xff).toString(16).padStart(2,'0');return h;}).join('');
  }
  // 脚本里真实出现过的档位名（24bit 是 flac24bit 的另一种写法）。
  const QUALITY_RANK=['master','atmos_plus','atmos','flac24bit','24bit','hires','flac','320k','192k','128k','64k'];
  // 用户音质偏好 → 脚本声明的音质档；洛雪按 qualitys 交集传 type，缺了脚本会退回最低档或直接拒绝。
  const pickQuality=(list,pref)=>{
    const have=(Array.isArray(list)?list:[]).filter(q=>typeof q==='string');
    if(!have.length)return '128k';
    if(pref==='standard')return have.includes('128k')?'128k':have[have.length-1];
    for(const q of QUALITY_RANK)if(have.includes(q))return q;
    return have[0];
  };
  const toBytes=value=>value instanceof Uint8Array?value:value instanceof ArrayBuffer?new Uint8Array(value):new Uint8Array(value||0);
  const bytesToText=(bytes,format)=>{
    const u=toBytes(bytes),fmt=String(format||'utf8').toLowerCase();
    if(fmt==='hex')return Array.from(u).map(b=>b.toString(16).padStart(2,'0')).join('');
    if(fmt==='base64')return btoa(Array.from(u).map(b=>String.fromCharCode(b)).join(''));
    if(fmt==='latin1'||fmt==='binary')return Array.from(u).map(b=>String.fromCharCode(b)).join('');
    return new TextDecoder().decode(u);
  };
  // Scripts treat zlib results as Node Buffers: they call .toString('hex') and .length on them.
  const asBuffer=value=>{
    const u=toBytes(value);
    try{Object.defineProperty(u,'toString',{value:function(encoding){return bytesToText(u,encoding);},enumerable:false});}catch{}
    return u;
  };
  // LX hands scripts a parsed object when the response is JSON; string-only bodies break resp.body.field.
  const bodyOf=response=>{
    const body=response&&response.data;
    if(typeof body!=='string')return body;
    const headers=response&&response.headers||{};
    const type=String(headers['content-type']||headers['Content-Type']||'').toLowerCase();
    if(!type.includes('json'))return body;
    try{return JSON.parse(body);}catch{return body;}
  };
  const zlibRun=(kind,input,raw)=>{
    const name=(kind==='inflate'?'DecompressionStream':'CompressionStream');
    if(typeof globalThis[name]!=='function')return Promise.reject(Error('此环境不支持 '+kind));
    const stream=new globalThis[name](raw?'deflate-raw':'deflate');
    return new Response(new Blob([toBytes(input)]).stream().pipeThrough(stream)).arrayBuffer()
      .then(buf=>asBuffer(new Uint8Array(buf)),()=>{
        if(!raw)return zlibRun(kind,input,true);
        throw Error('解压失败');
      });
  };
  const userVars=Object.freeze(Object.assign({},(job&&job.vars)||{}));
  // Only MusicFree plugins look for a Node-style `global`; exposing it to LX scripts makes them take Node paths and fail.
  if(job&&job.mode==='musicfree'){
    try{
      if(typeof globalThis.global==='undefined')globalThis.global={getUserVariables:()=>userVars,userVariables:userVars};else if(!globalThis.global.userVariables)try{globalThis.global.userVariables=userVars;}catch{}
      globalThis.getUserVariables=()=>userVars;
      globalThis.userVariables=userVars;
    }catch{}
  }
  const env=Object.freeze({getUserVariables:()=>userVars,userVariables:userVars,appVersion:'0.2.5',os:'android',lang:'zh-CN',capabilities:Object.freeze({})});
  const mfProcess=Object.freeze({platform:'android',version:'0.2.5',env});
  let lx, lxHandler, lxInit, initialized = Promise.resolve(null);
  if(job.mode==='lx') initialized=new Promise(resolve=>{lxInit=resolve;});
  // 不论判定成哪种格式都构造并挂载 lx：脚本自己会检查，缺了只会得到「环境未就绪」。
  {
    lx=Object.freeze({EVENT_NAMES:Object.freeze({request:'request',inited:'inited',updateAlert:'updateAlert'}),version:'2.0.0',
      on:(event,fn)=>{if(event==='request'&&typeof fn==='function')lxHandler=fn;return Promise.resolve();},
      send:(event,data)=>{if(event==='inited'&&lxInit)lxInit(data);else if(event==='inited')return Promise.reject(Error('Script is inited'));return Promise.resolve();},
      request:(url,opts,cb)=>{
        if(typeof opts==='function'){cb=opts; opts={};}
        try{relay('log')('lx.request '+(typeof url==='string'?url.slice(0,200):String(url)));}catch{}
        const o=opts||{};
        let pendingCall;
        try{
          pendingCall=http(url,{method:o.method||'get',headers:o.headers,body:o.body,form:o.form,formData:o.formData,timeout:o.timeout});
        }catch(e){
          // 同步抛错会被脚本自己的 catch 吞掉，只表现为 30 秒后超时。
          try{relay('log')('http call throw: '+(e&&e.message));}catch{}
          cb(e);return ()=>{};
        }
        if(!pendingCall||typeof pendingCall.then!=='function'){
          try{relay('log')('http returned non-promise');}catch{}
          cb(Error('音源请求未能发起。'));return ()=>{};
        }
        let settled=false;
        pendingCall.then(
          r=>{if(settled)return;settled=true;cb(null,{statusCode:r.status,statusMessage:r.statusText||'',headers:r.headers,bytes:r.bytes,body:bodyOf(r)},bodyOf(r));},
          e=>{if(settled)return;settled=true;try{relay('log')('http reject: '+(e&&e.message));}catch{}cb(e);});
        return {abort(){settled=true;}};
      },
      // 脚本按桌面版写：env 与 utils 的形状必须和 lx-music-desktop 一致，否则算签名/解压的源会直接失败。
      env:'desktop',
      currentScriptInfo:Object.freeze({name:job.name||'',version:job.version||'',rawScript:job.code}),
      utils:Object.freeze({
        crypto:Object.freeze({
          md5:value=>md5(value),
          randomBytes:size=>{const n=Math.max(0,Math.min(1024,size|0));const out=new Uint8Array(n);(self.crypto||globalThis.crypto).getRandomValues(out);return out;},
          aesEncrypt:(buffer,mode,key,iv)=>{const m=String(mode||'aes-128-ecb').toLowerCase();return aesCipher(buffer,key,{iv:/cbc/.test(m)?iv:null});},
          rsaEncrypt:(buffer,key)=>rsaEncryptNoPadding(buffer,key)
        }),
        buffer:Object.freeze({
          // 官方是 Buffer.from(...args)：第二个参数是编码，忽略它会得到错误的字节，签名全错。
          from:(value,encoding)=>{
            if(value instanceof Uint8Array)return asBuffer(value);
            if(Array.isArray(value))return asBuffer(Uint8Array.from(value));
            const text=String(value??'');
            const enc=String(encoding||'').toLowerCase();
            if(enc==='hex'){
              const out=new Uint8Array(Math.floor(text.length/2));
              for(let i=0;i<out.length;i++)out[i]=parseInt(text.substr(i*2,2),16)||0;
              return asBuffer(out);
            }
            if(enc==='base64'||enc==='base64url'){
              const bin=atob(text.replace(/-/g,'+').replace(/_/g,'/'));
              return asBuffer(Uint8Array.from(bin,c=>c.charCodeAt(0)));
            }
            if(enc==='latin1'||enc==='binary')return asBuffer(Uint8Array.from(text,c=>c.charCodeAt(0)&255));
            return asBuffer(new TextEncoder().encode(text));
          },
          bufToString:(buf,format)=>{
            const u=buf instanceof Uint8Array?buf:new Uint8Array(buf);
            const fmt=String(format||'utf8').toLowerCase();
            if(fmt==='hex')return Array.from(u).map(b=>b.toString(16).padStart(2,'0')).join('');
            if(fmt==='base64')return btoa(Array.from(u).map(b=>String.fromCharCode(b)).join(''));
            if(fmt==='latin1'||fmt==='binary')return Array.from(u).map(b=>String.fromCharCode(b)).join('');
            return new TextDecoder().decode(u);
          },
          concat:(list,total)=>{
            const parts=(Array.isArray(list)?list:[]).map(toBytes);
            const size=typeof total==='number'?total:parts.reduce((sum,item)=>sum+item.length,0);
            const out=new Uint8Array(size);let at=0;
            for(const item of parts){if(at>=size)break;out.set(item.subarray(0,Math.min(item.length,size-at)),at);at+=item.length;}
            return asBuffer(out);
          },
          byteLength:(value,encoding)=>toBytes(typeof value==='string'?new TextEncoder().encode(value):value).length
        }),
        zlib:Object.freeze({
          inflate:(buf,cb)=>{zlibRun('inflate',buf,false).then(v=>cb&&cb(null,v),e=>cb?cb(e):null);},
          deflate:(buf,cb)=>{zlibRun('deflate',buf,false).then(v=>cb&&cb(null,v),e=>cb?cb(e):null);}
        })
      })});
    globalThis.lx=lx;
    try{relay('log')('rawScriptLen='+String(((lx.currentScriptInfo&&lx.currentScriptInfo.rawScript)||'').length)+' codeLen='+String((job.code||'').length));}catch{}
    self.lx=lx;
    // 不少 LX 脚本按浏览器写法读 window.lx / document.currentScript，Worker 里没有这两个全局。
    // 只提供只读占位，避免它们抛「lx 环境未就绪」。
    if(!globalThis.window)globalThis.window=globalThis;
    if(!globalThis.document)globalThis.document=Object.freeze({currentScript:Object.freeze({textContent:job.code}),createElement:()=>Object.freeze({})});
  }
  // Scripts declare local names such as `env`; adapter bindings live in the outer scope.
  // 脚本自己的输出（后端数、失败原因）是最有用的线索，转发到原生日志。
  const relay=(level)=> (...args)=>{
    try{send(pack({type:'console',level,text:args.map(a=>{try{return typeof a==='string'?a:JSON.stringify(a);}catch{return String(a);}}).join(' ')}));}catch{}
  };
  globalThis.console={log:relay('log'),info:relay('info'),warn:relay('warn'),error:relay('error'),debug:relay('log')};
  new Function('module','exports','require','env','lx','URL','process','__musicfree_require',`'use strict';\nreturn function(){\n${job.code}\n};`)(module,module.exports,requireModule,env,lx,URL,mfProcess,requireModule)();
  if(job.mode==='musicfree') {
    const plugin=module.exports?.default||module.exports;
    if(!bounded(plugin?.platform,80) || typeof plugin?.search!=='function')throw Error('此 MusicFree 脚本没有可用的单曲搜索接口。');
    if(job.op==='inspect')return {name:bounded(plugin.name||plugin.platform,80),platform:bounded(plugin.platform,80),version:bounded(plugin.version,32),lyric:typeof plugin.getLyric==='function',author:bounded(plugin.author,100),description:bounded(plugin.description,300),homepage:bounded(plugin.homepage,300),vars:plugin.userVariables||null};
    if(job.op==='search') {
      const type=['music','artist','playlist','album','lyric'].includes(args.type)?args.type:'music';
      // 旧插件把歌单叫 sheet；官方 normalizer 会按 supportedSearchType 把 playlist 换发 sheet。
      const declared=Array.isArray(plugin.supportedSearchType)?plugin.supportedSearchType:[];
      const wireType=type==='playlist'&&declared.includes('sheet')?'sheet':type;
      const result=await plugin.search(args.query,Math.max(1,Number(args.page)||1),wireType);
      if(!Array.isArray(result?.data))throw Error('MusicFree 搜索结果未返回 data 数组。');
      return {type,rows:pluginRows(result.data,plugin.platform,25)};
    }
    const item=args.item;
    if(job.op==='entity'){
      let value=null;
      if(args.type==='artist'){
        if(typeof plugin.getArtistWorks==='function')value=await plugin.getArtistWorks(item,1,'music');
      }else{
        if(typeof plugin.getPlaylistInfo==='function')value=await plugin.getPlaylistInfo(item,1);
        else if(typeof plugin.getMusicSheetInfo==='function')value=await plugin.getMusicSheetInfo(item,1);
        else value={musicList:Array.isArray(item.musicList)?item.musicList:[],playlistItem:item};
      }
      const rows=Array.isArray(value?.musicList)?value.musicList:Array.isArray(value?.data)?value.data:[];
      const meta=value?.playlistItem||value?.sheetItem||value?.artistItem||item;
      return {rows:pluginRows(rows,plugin.platform,200),title:bounded(meta?.title||meta?.name||'',160),cover:bounded(meta?.artwork||meta?.coverImg||meta?.avatar||'',4096)};
    }
    if(job.op==='lyric')return lyric(typeof plugin.getLyric==='function'?await plugin.getLyric(item):'');
    if(job.op==='play'){
      const quality=['low','standard','high','super'].includes(args.quality)?args.quality:'standard';
      return audio(typeof plugin.getMediaSource==='function'?await plugin.getMediaSource(item,quality):item.qualities?.[quality]||item.url);
    }
  }
  if(job.mode==='lx') {
    const info=await initialized;
    if(info&&info.status===false)throw Error(bounded(info.msg,160)||'音源初始化失败');
    const entries=Object.entries(info?.sources||{}).filter(([key,value])=>/^[a-z\d_-]{1,24}$/i.test(key)&&value?.actions?.includes('musicUrl'));
    if(!lxHandler||!entries.length)throw Error('LX 脚本没有声明可用的 musicUrl 源。');
    const providers=entries.map(([key,value])=>{const qualitys=(value.qualitys||value.qualities||[]).filter(q=>typeof q==='string').slice(0,12);return {key,name:bounded(value.name,40)||key,quality:pickQuality(qualitys,'auto'),qualitys,lyric:value.actions.includes('lyric')};});
    if(job.op==='inspect')return {name:bounded(job.code.match(/@name\s+([^\r\n*]+)/)?.[1],80)||'LX 自定义源',version:bounded(job.code.match(/@version\s+([^\r\n*]+)/)?.[1],32),providers};
    const selected=providers.find(p=>p.key===args.provider);
    if(!selected)throw Error('此 LX 音源不支持所选平台。');
    // 跨平台换源：主源失败后依次试脚本声明的其他平台，后端按歌名/歌手匹配。
    if(job.op==='play'){
      const order=args.exact===true?[selected.key]:[selected.key,...((args.fallback||[]).filter(key=>key!==selected.key))];
      let last='';
      // 和洛雪桌面版一致：同一个源按音质从高到低逐个试。
      // 只试一次高音质（例如 flac）在没有 VIP 的源上必然拿到空地址，会误判成「音源未返回地址」。
      const rank=q=>{const i=QUALITY_RANK.indexOf(q);return i<0?0:QUALITY_RANK.length-i;};
      for(const key of order){
        const provider=providers.find(item=>item.key===key);
        if(!provider)continue;
        // 先试要的档；取不到就顺着一级一级往下降，最后才落到最通用的 128k。
        const declared=(provider.qualitys.length?provider.qualitys:['128k']).slice();
        const want=typeof args.quality==='string'?args.quality.trim():'';
        const below=want?declared.filter(q=>q!==want&&rank(q)<rank(want)).sort((x,y)=>rank(y)-rank(x)).slice(0,3):[];
        const types=args.exact===true?(want?[want]:[]):want?[want].concat(below):declared.slice().sort((x,y)=>rank(y)-rank(x)).slice(0,4);
        for(const type of types){
          try{
            const value=await lxHandler({source:key,action:'musicUrl',info:{musicInfo:args.item,type}});
            const out=audio(value);
            if(out&&out.url){out.type=type;return out;}
          }catch(e){last=errorText(e);}
        }
      }
      throw Error(last||'音源没有返回可用地址');
    }
    if(job.op==='lyric')return lyric(selected.lyric?await lxHandler({source:selected.key,action:'lyric',info:{musicInfo:args.item,type:'128k'}}):'');
  }
  throw Error('此音源不支持该操作。');
}
self.onmessage=({data})=>{
  let job;
  try { job=JSON.parse(data); } catch { return; }
  if(job.type==='http-result') {
    const waiting=pending.get(job.key); if(!waiting)return;
    pending.delete(job.key);if(waiting.timer)clearTimeout(waiting.timer);
    if(job.error)waiting.reject(Error(job.error)); else {
      const headers={};for(const [key,value] of Object.entries(job.headers||{}))headers[key.toLowerCase()]=value;
      const contentType=job.contentType||headers['content-type']||'';headers['content-type']=contentType;
      try{
        const buffer=typeof job.bodyBase64==='string'?Uint8Array.from(atob(job.bodyBase64),c=>c.charCodeAt(0)).buffer:null;
        const text=typeof job.body==='string'?job.body:'';
        let body=text;try{body=JSON.parse(text);}catch{}
        waiting.resolve({data:body,text,buffer,status:job.status,bytes:job.bytes??buffer?.byteLength??0,contentType,headers,url:job.url||'',statusText:job.statusText||''});
      }catch(error){waiting.reject(error);}
    }
    return;
  }
  if(started)return;
  started=true;
  execute(job).then(value=>send(pack({value}))).catch(error=>send(pack({error:errorText(error)})));
};
