// 极简 Minecraft RCON 客户端（1.19.2 服务端 enable-rcon=true 时用）
// 用法: node rcon.js <host> <port> <password> "cmd1" "cmd2" ...
const net = require('node:net');

const [, , host, portS, pass, ...cmds] = process.argv;
if (!host || !portS || !pass) {
  console.error('usage: node rcon.js <host> <port> <password> "cmd1" ...');
  process.exit(2);
}
const port = parseInt(portS, 10);

function pkt(id, type, body) {
  const b = Buffer.from(body, 'utf8');
  const buf = Buffer.alloc(14 + b.length);
  buf.writeInt32LE(10 + b.length, 0);
  buf.writeInt32LE(id, 4);
  buf.writeInt32LE(type, 8);
  b.copy(buf, 12);
  buf.writeInt16LE(0, 12 + b.length);
  return buf;
}

const sock = net.createConnection({ host, port }, () => {});
let buf = Buffer.alloc(0);
let stage = 'auth';
let queue = [...cmds];
let lastBody = '';

sock.on('connect', () => {
  sock.write(pkt(1, 3, pass)); // SERVERDATA_AUTH
});

sock.on('data', (d) => {
  buf = Buffer.concat([buf, d]);
  while (buf.length >= 4) {
    const len = buf.readInt32LE(0);
    if (buf.length < len + 4) break;
    const id = buf.readInt32LE(4);
    const type = buf.readInt32LE(8);
    const body = buf.slice(12, 4 + len - 2).toString('utf8');
    buf = buf.slice(4 + len);

    if (stage === 'auth') {
      if (id === -1) { console.error('AUTH_FAILED'); process.exit(3); }
      if (type === 2) { stage = 'cmd'; next(); }
      continue;
    }
    if (type === 0) {
      lastBody = body;
      console.log('RESP: ' + body.trim());
      next();
    }
  }
});

function next() {
  if (queue.length === 0) {
    console.log('ALL_DONE');
    sock.end();
    return;
  }
  const c = queue.shift();
  console.log('SEND> ' + c);
  sock.write(pkt(2, 2, c));
}

sock.on('error', (e) => { console.error('SOCK_ERR ' + e.message); process.exit(4); });
sock.on('close', () => { console.log('CLOSED'); process.exit(0); });
setTimeout(() => { console.error('TIMEOUT'); process.exit(5); }, 120000);
