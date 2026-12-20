import * as crypto from 'node:crypto';
import type * as http from 'node:http';
import type { Duplex } from 'node:stream';

const WS_GUID = '258EAFA5-E914-47DA-95CA-C5AB0DC85B11';

export interface WsConnection {
  id: string;
  sendJson: (payload: unknown) => void;
  close: () => void;
  onMessage?: (data: Record<string, unknown>) => void;
  onClose?: () => void;
}

function encodeTextFrame(text: string): Buffer {
  const payload = Buffer.from(text, 'utf8');
  const len = payload.length;
  let header: Buffer;

  if (len < 126) {
    header = Buffer.alloc(2);
    header[0] = 0x81; // FIN + Text frame
    header[1] = len;
  } else if (len < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x81;
    header[1] = 126;
    header.writeUInt16BE(len, 2);
  } else {
    header = Buffer.alloc(10);
    header[0] = 0x81;
    header[1] = 127;
    header.writeBigUInt64BE(BigInt(len), 2);
  }

  return Buffer.concat([header, payload]);
}

export function upgradeToWebSocket(
  req: http.IncomingMessage,
  socket: Duplex,
  onReady: (conn: WsConnection) => void
): void {
  const key = req.headers['sec-websocket-key'];
  if (!key || typeof key !== 'string') {
    socket.destroy();
    return;
  }

  const accept = crypto
    .createHash('sha1')
    .update(key + WS_GUID)
    .digest('base64');

  const headers = [
    'HTTP/1.1 101 Switching Protocols',
    'Upgrade: websocket',
    'Connection: Upgrade',
    `Sec-WebSocket-Accept: ${accept}`,
    '\r\n'
  ];
  socket.write(headers.join('\r\n'));

  let closed = false;
  let rxBuffer = Buffer.alloc(0);

  const conn: WsConnection = {
    id: crypto.randomUUID().slice(0, 10),
    sendJson(payload: unknown) {
      if (closed) return;
      try {
        socket.write(encodeTextFrame(JSON.stringify(payload)));
      } catch {
        // socket encerrado
      }
    },
    close() {
      if (closed) return;
      closed = true;
      try {
        socket.end(Buffer.from([0x88, 0x00]));
      } catch {
        socket.destroy();
      }
    }
  };

  const triggerClose = () => {
    if (closed) return;
    closed = true;
    conn.onClose?.();
  };

  socket.on('data', (chunk: Buffer) => {
    rxBuffer = Buffer.concat([rxBuffer, chunk]);

    while (rxBuffer.length >= 2) {
      const firstByte = rxBuffer[0];
      const secondByte = rxBuffer[1];
      const opcode = firstByte & 0x0f;
      const isMasked = (secondByte & 0x80) !== 0;
      let payloadLen = secondByte & 0x7f;
      let offset = 2;

      if (payloadLen === 126) {
        if (rxBuffer.length < 4) return;
        payloadLen = rxBuffer.readUInt16BE(2);
        offset = 4;
      } else if (payloadLen === 127) {
        if (rxBuffer.length < 10) return;
        payloadLen = Number(rxBuffer.readBigUInt64BE(2));
        offset = 10;
      }

      const maskLen = isMasked ? 4 : 0;
      if (rxBuffer.length < offset + maskLen + payloadLen) {
        return;
      }

      const mask = isMasked ? rxBuffer.subarray(offset, offset + 4) : null;
      offset += maskLen;
      const data = Buffer.from(rxBuffer.subarray(offset, offset + payloadLen));
      rxBuffer = rxBuffer.subarray(offset + payloadLen);

      if (mask) {
        for (let i = 0; i < data.length; i++) {
          data[i] ^= mask[i & 3];
        }
      }

      if (opcode === 0x08) {
        // Close frame
        triggerClose();
        socket.end();
        return;
      } else if (opcode === 0x09) {
        // Ping -> Pong
        const pong = Buffer.concat([Buffer.from([0x8a, data.length]), data]);
        socket.write(pong);
      } else if (opcode === 0x01) {
        // Text JSON frame
        try {
          const parsed = JSON.parse(data.toString('utf8')) as Record<string, unknown>;
          conn.onMessage?.(parsed);
        } catch {
          // frame inválido ignorado
        }
      }
    }
  });

  socket.on('close', triggerClose);
  socket.on('end', triggerClose);
  socket.on('error', triggerClose);

  onReady(conn);
}
