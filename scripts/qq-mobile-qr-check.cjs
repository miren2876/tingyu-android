const assert=require('node:assert/strict'), fs=require('node:fs'), vm=require('node:vm');
const path=require('node:path');
const sockets=[];
class TestSocket {
  constructor(url,sub){this.url=url;this.sub=sub;this.sent=[];this.readyState=1;sockets.push(this);}
  send(value){this.sent.push([...value]);}
  close(){this.readyState=3;}
  give(...bytes){this.onmessage({data:Uint8Array.from(bytes).buffer});}
}
const ctx=vm.createContext({WebSocket:TestSocket,TextEncoder,TextDecoder,ArrayBuffer,Uint8Array,setInterval:()=>1,clearInterval:()=>{}});
vm.runInContext(fs.readFileSync(path.join(__dirname,'../web/sandbox/qq-mobile-qr.js'),'utf8'),ctx);
const transport=ctx.tingyuQrTransport,id='user-generated-qr-id-fixture',client='local-test-client';
const types=()=>Array.from(transport.drain(),e=>e.type);
const s=v=>{const b=Buffer.from(v);return [b.length>>>8,b.length&255,...b];};
transport.start('foreign/path',client);assert.deepEqual(types(),['error']);assert.equal(sockets.length,0);
transport.start(id,client);const first=sockets[0];assert.equal(first.url,'wss://mu.y.qq.com/ws/handshake');assert.equal(first.sub,'mqtt');first.onopen();assert.equal(first.sent[0][0],0x10);
const ref=[0x1c,...s('valid-shard')];first.give(0x20,3+ref.length,0,0x9c,ref.length,...ref);
assert.equal(first.readyState,3);const active=sockets[1];assert.equal(active.url,'wss://mu.y.qq.com/ws/valid-shard');active.onopen();
active.give(0x20,3,0,0,0);assert.equal(active.sent.at(-1)[0],0x82);
active.give(0x90,4,0,1,0,0);assert.deepEqual(types(),['waiting']);
function publish(topic,type,payload='{}'){
  const properties=[0x26,...s('type'),...s(type)];const body=[...s(topic),properties.length,...properties,...Buffer.from(payload)];
  assert.ok(body.length<128);active.give(0x30,body.length,...body);
}
publish('management.qrcode_login/someone-elses-qr','cookies');assert.deepEqual(types(),[]);
publish('management.qrcode_login/'+id,'scanned');assert.deepEqual(types(),['scanned']);
publish('management.qrcode_login/'+id,'cookies','{"proof":"fixture"}');assert.deepEqual(types(),['cookies']);assert.equal(active.readyState,3);
transport.start(id,client);const last=sockets.at(-1);last.onopen();const bad=[0x1c,...s('evil.example')];last.give(0x20,3+bad.length,0,0x9c,bad.length,...bad);
assert.deepEqual(types(),['error']);assert.equal(sockets.length,3);
console.log('PASS: QQ QR topic binding, handshake, scan states, same-host redirects and terminal cleanup');
