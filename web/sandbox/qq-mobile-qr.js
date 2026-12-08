/* Local QQ mobile authorization transport. Loaded only inside the isolated native login dialog. */
(() => {
  const host = 'wss://mu.y.qq.com/ws/';
  const MAX = 65536, encoder = new TextEncoder(), decoder = new TextDecoder('utf-8', { fatal: true });
  const varint = n => {
    const a = [];
    do { const b = n & 127; n >>>= 7; a.push(b | (n ? 128 : 0)); } while (n);
    return a;
  };
  const text = s => { const a = encoder.encode(s); return [a.length >>> 8, a.length & 255, ...a]; };
  const packet = (head, body) => Uint8Array.from([head, ...varint(body.length), ...body]);
  const props = (pairs, auth) => {
    const data = auth ? [0x15, ...text(auth)] : [];
    for (const [k, v] of pairs) data.push(0x26, ...text(k), ...text(v));
    return [...varint(data.length), ...data];
  };
  function size(a, p) {
    let n = 0, mult = 1;
    for (let i = 0; i < 4 && p + i < a.length; ++i) {
      const b = a[p + i]; n += (b & 127) * mult; mult *= 128;
      if (!(b & 128)) return [n, p + i + 1];
    }
    if (a.length >= p + 4) throw Error('invalid packet length');
    return null;
  }
  function cursor(a, at = 0) {
    let p = at;
    function slice(n) { if (n < 0 || p + n > a.length) throw Error('truncated packet'); const v = a.subarray(p, p + n); p += n; return v; }
    const byte = () => slice(1)[0];
    const u16 = () => (byte() << 8) | byte();
    const str = () => decoder.decode(slice(u16()));
    const int = () => { const r = size(a, p); if (!r) throw Error('truncated property'); p = r[1]; return r[0]; };
    return { byte, u16, str, int, slice, get left() { return a.length - p; } };
  }
  function properties(c) {
    const p = cursor(c.slice(c.int())), result = {};
    while (p.left) {
      const k = p.byte();
      if (k === 0x26) { const name = p.str(), v = p.str(); if (name === 'type') result.type = v; }
      else if (k === 0x1c) result.reference = p.str();
      else if ([3,8,0x12,0x15,0x1a,0x1f].includes(k)) p.str();
      else if ([9,0x16].includes(k)) p.slice(p.u16());
      else if (k === 0x0b) p.int();
      else if ([0x13,0x21,0x22,0x23].includes(k)) p.slice(2);
      else if ([2,0x11,0x18,0x27].includes(k)) p.slice(4);
      else if ([1,0x17,0x19,0x24,0x25,0x28,0x29,0x2a].includes(k)) p.slice(1);
      else throw Error('unexpected MQTT property');
    }
    return result;
  }
  let socket, heartbeat, generation = 0, events = [];
  function stop() {
    generation++;
    clearInterval(heartbeat);
    if (socket) { try { socket.close(); } catch {} socket = null; }
  }
  function start(id, client) {
    stop(); events = [];
    if (!/^[A-Za-z0-9_.-]{8,256}$/.test(id) || !/^[A-Za-z0-9_-]{12,48}$/.test(client)) { events.push({type:'error'}); return; }
    const run = generation, topic = 'management.qrcode_login/' + id;
    let redirects = 0;
    const event = (type, payload) => { if (events.length < 8) events.push({type, payload}); };
    function fail() { if (run === generation) { event('error'); stop(); } }
    function connect(segment) {
      clearInterval(heartbeat);
      const ws = socket = new WebSocket(host + segment, 'mqtt');
      const active = () => run === generation && ws === socket;
      let pending = new Uint8Array(0), phase = 0;
      ws.binaryType = 'arraybuffer';
      ws.onopen = () => { if(active()) ws.send(packet(0x10, [
        ...text('MQTT'), 5, 2, 0, 45, ...props([['tmeAppID','qqmusic'],['business','management'],['hashTag',id],['clientTag','management.user'],['userID',id]],'pass'), ...text(client)
      ])); };
      ws.onerror = ws.onclose = () => { if (active()) fail(); };
      ws.onmessage = e => {
        if (!active()) return;
        try {
          if (!(e.data instanceof ArrayBuffer) || pending.length + e.data.byteLength > MAX) throw Error('oversized message');
          const bytes = new Uint8Array(pending.length + e.data.byteLength); bytes.set(pending); bytes.set(new Uint8Array(e.data), pending.length);
          let at = 0;
          while (at < bytes.length) {
            const head = bytes[at], kind = head >>> 4, len = size(bytes, at + 1);
            if (!len) break;
            const [n, p] = len;
            if (n > MAX) throw Error('oversized MQTT packet');
            if (p + n > bytes.length) break;
            const r = cursor(bytes.subarray(p, p + n)); at = p + n;
            if (kind === 2 && phase === 0) {
              r.byte(); const reason = r.byte(), opts = properties(r);
              if ([0x9c,0x9d].includes(reason) && /^[A-Za-z0-9_-]{1,160}$/.test(opts.reference || '') && redirects++ < 3) {
                socket = null; ws.close(); connect(opts.reference); return;
              }
              if (reason !== 0) throw Error('broker refused connection');
              phase = 1;
              ws.send(packet(0x82,[0,1,...props([['authorization','tmelogin'],['pubsub','unicast']]),...text(topic),0]));
              heartbeat = setInterval(() => { if(active() && ws.readyState===1) ws.send(new Uint8Array([0xc0,0])); }, 25000);
            } else if (kind === 9 && phase === 1) {
              if (r.u16() !== 1) throw Error('wrong subscription');
              properties(r); if (r.byte() > 2) throw Error('broker refused subscription');
              phase = 2; event('waiting');
            } else if (kind === 3 && phase > 0) {
              const name = r.str(), qos = (head >>> 1) & 3;
              if (qos > 1) throw Error('unsupported delivery level');
              const mid = qos ? r.u16() : 0;
              const type = properties(r).type;
              if (name !== topic) continue;
              if (qos) ws.send(packet(0x40,[mid >>> 8,mid & 255]));
              if (type === 'cookies') {
                if (r.left > 32768) throw Error('oversized authorization payload');
                const payload = JSON.parse(decoder.decode(r.slice(r.left)));
                if (!payload || typeof payload !== 'object') throw Error('expected authorization payload');
                event(type,payload); stop(); return;
              }
              if (['scanned','canceled','timeout','loginFailed'].includes(type)) event(type);
              if (['canceled','timeout','loginFailed'].includes(type)) { stop(); return; }
            } else if (kind === 14) throw Error('broker closed connection');
          }
          pending = bytes.slice(at);
        } catch { fail(); }
      };
    }
    try { connect('handshake'); } catch { fail(); }
  }
  globalThis.tingyuQrTransport = {start, stop, drain: () => { const result = events; events = []; return result; }};
})();
