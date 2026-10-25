// qqbot <-> NapCat 的 WebSocket 缓冲代理
// NapCat 侧连接始终由代理保持；qqbot 重启期间事件先缓存，新连接上来后补发。
const WebSocket = require('ws');

const PORT = Number(process.env.PORT || 3002);
const UPSTREAM = process.env.UPSTREAM || 'ws://napcat:3001';
const TOKEN = process.env.NAPCAT_ACCESS_TOKEN || '';
const MAX_BUFFER = Number(process.env.MAX_BUFFER || 500);
const MAX_AGE_MS = Number(process.env.MAX_AGE_MS || 5 * 60 * 1000);

let upstream = null;
let downstream = null;
let buffer = [];
let upstreamReady = false;

function log(...args) {
  console.log(new Date().toISOString(), ...args);
}

function bufferEvent(data) {
  buffer.push({ at: Date.now(), data });
  const cutoff = Date.now() - MAX_AGE_MS;
  buffer = buffer.filter((x) => x.at >= cutoff);
  if (buffer.length > MAX_BUFFER) {
    buffer.splice(0, buffer.length - MAX_BUFFER);
  }
}

function connectUpstream() {
  const headers = TOKEN ? { Authorization: `Bearer ${TOKEN}` } : {};
  const ws = new WebSocket(UPSTREAM, { headers });
  upstream = ws;

  ws.on('open', () => {
    upstreamReady = true;
    log('已连接 NapCat:', UPSTREAM);
  });

  ws.on('message', (raw) => {
    const text = raw.toString();
    if (downstream && downstream.readyState === WebSocket.OPEN) {
      downstream.send(text);
    } else {
      bufferEvent(text);
    }
  });

  ws.on('close', () => {
    upstreamReady = false;
    log('NapCat 连接断开，2 秒后重连');
    setTimeout(connectUpstream, 2000);
  });

  ws.on('error', (err) => {
    log('NapCat 连接错误:', err.message);
  });
}

function flushBuffer(ws) {
  if (!buffer.length) return;
  log(`补发缓存事件 ${buffer.length} 条`);
  for (const item of buffer) {
    if (ws.readyState !== WebSocket.OPEN) break;
    ws.send(item.data);
  }
  buffer = [];
}

const server = new WebSocket.Server({ port: PORT }, () => {
  log('代理已启动，监听', PORT);
  connectUpstream();
});

server.on('connection', (ws, req) => {
  log('qqbot 已连接，来源', req.socket.remoteAddress);
  if (downstream && downstream.readyState === WebSocket.OPEN) {
    try {
      downstream.close(1000, 'replaced');
    } catch (e) {
      // 忽略
    }
  }
  downstream = ws;
  flushBuffer(ws);

  ws.on('message', (raw) => {
    if (upstream && upstream.readyState === WebSocket.OPEN) {
      upstream.send(raw.toString());
    }
  });

  ws.on('close', () => {
    log('qqbot 连接断开，事件进入缓存');
    if (downstream === ws) {
      downstream = null;
    }
  });

  ws.on('error', (err) => {
    log('qqbot 连接错误:', err.message);
  });
});

setInterval(() => {
  log(`状态 upstream=${upstreamReady ? 'up' : 'down'} downstream=${downstream ? 'up' : 'down'} buffer=${buffer.length}`);
}, 60000);
