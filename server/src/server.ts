import * as fs from 'node:fs';
import * as http from 'node:http';
import * as os from 'node:os';
import * as path from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  createInitialBoard,
  placeCueBallAuthoritative,
  serializeBalls,
  simulateAndJudgeShot
} from './authoritativePhysics.ts';
import type { AuthoritativeBoard } from './authoritativePhysics.ts';
import { upgradeToWebSocket } from './wsProtocol.ts';
import type { WsConnection } from './wsProtocol.ts';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const WALLETS_DB_PATH = path.resolve(__dirname, '..', 'wallets_db.json');

const PORT = Number(process.env.PORT || 3456);
const BET_AMOUNT = 50;
const POT_AMOUNT = 100;

interface PlayerProfile {
  playerId: string;
  playerName: string;
  coins: number;
  maxAllowedForce: number;
  maxAllowedSpin: number;
  maxAllowedTempo: number;
  wins: number;
  losses: number;
}

interface QueuedPlayer {
  conn: WsConnection;
  profile: PlayerProfile;
  forceLevel: number;
  spinLevel: number;
  tempoLevel: number;
}

interface MatchRoom {
  roomId: string;
  players: [QueuedPlayer, QueuedPlayer];
  board: AuthoritativeBoard;
  turnTimer: ReturnType<typeof setTimeout> | null;
  finished: boolean;
}

const profilesDb = new Map<string, PlayerProfile>();

function loadProfilesDb(): void {
  if (!fs.existsSync(WALLETS_DB_PATH)) return;
  try {
    const raw = JSON.parse(fs.readFileSync(WALLETS_DB_PATH, 'utf8')) as PlayerProfile[];
    for (const p of raw) {
      profilesDb.set(p.playerId, p);
    }
  } catch {
    // iniciar banco limpo se corrompido
  }
}

function saveProfilesDb(): void {
  try {
    fs.writeFileSync(WALLETS_DB_PATH, JSON.stringify([...profilesDb.values()], null, 2), 'utf8');
  } catch {
    // ignorar falha temporária de escrita
  }
}

function getOrCreateAuthoritativeProfile(
  playerId: string,
  playerName: string,
  initialClientCoins: number
): PlayerProfile {
  const existing = profilesDb.get(playerId);
  if (existing) {
    existing.playerName = playerName || existing.playerName;
    if (existing.coins < BET_AMOUNT && initialClientCoins === BET_AMOUNT) {
      // Permite bônus de resgate legítimo de +50 moedas quando zerado
      existing.coins = BET_AMOUNT;
    }
    return existing;
  }
  const safeStartCoins = Number.isFinite(initialClientCoins)
    ? Math.max(50, Math.min(50000, Math.round(initialClientCoins)))
    : 200;
  const created: PlayerProfile = {
    playerId,
    playerName: playerName || 'Jogador',
    coins: safeStartCoins,
    maxAllowedForce: 10,
    maxAllowedSpin: 10,
    maxAllowedTempo: 10,
    wins: 0,
    losses: 0
  };
  profilesDb.set(playerId, created);
  saveProfilesDb();
  return created;
}

function getLocalWifiIps(): string[] {
  const nets = os.networkInterfaces();
  const out: string[] = [];
  for (const list of Object.values(nets)) {
    for (const iface of list ?? []) {
      if (iface.family === 'IPv4' && !iface.internal) {
        out.push(iface.address);
      }
    }
  }
  return out;
}

export function createArenaServer() {
  loadProfilesDb();

  let waitingPlayer: QueuedPlayer | null = null;
  const activeRooms = new Map<string, MatchRoom>();
  const connToRoom = new Map<string, { room: MatchRoom; slot: 0 | 1 }>();

  const turnSecondsFor = (qp: QueuedPlayer): number => 18 + qp.tempoLevel * 3;

  function armRoomTurnTimer(room: MatchRoom): void {
    if (room.turnTimer) clearTimeout(room.turnTimer);
    const activePlayer = room.players[room.board.currentTurn];
    const sec = turnSecondsFor(activePlayer);

    room.turnTimer = setTimeout(() => {
      if (room.finished) return;
      const next: 0 | 1 = room.board.currentTurn === 0 ? 1 : 0;
      room.board.currentTurn = next;
      room.board.ballInHand = true;
      room.board.isOpeningBreak = false;

      const nextSec = turnSecondsFor(room.players[next]);
      const payload = {
        type: 'turn_state',
        balls: serializeBalls(room.board.balls),
        currentTurn: next,
        p0Group: room.board.groups[0],
        p1Group: room.board.groups[1],
        ballInHand: true,
        isOpeningBreak: false,
        turnSeconds: nextSec,
        banner: `Tempo esgotado! Bola na mão para ${room.players[next].profile.playerName}.`
      };
      room.players[0].conn.sendJson(payload);
      room.players[1].conn.sendJson(payload);
      armRoomTurnTimer(room);
    }, (sec + 1) * 1000);
  }

  function finishMatch(room: MatchRoom, winnerSlot: 0 | 1, reason: string): void {
    if (room.finished) return;
    room.finished = true;
    if (room.turnTimer) clearTimeout(room.turnTimer);

    const loserSlot: 0 | 1 = winnerSlot === 0 ? 1 : 0;
    const winner = room.players[winnerSlot];
    const loser = room.players[loserSlot];

    winner.profile.coins += POT_AMOUNT;
    winner.profile.wins++;
    loser.profile.losses++;
    saveProfilesDb();

    winner.conn.sendJson({
      type: 'match_over',
      winnerSlot,
      yourCoins: winner.profile.coins,
      reason
    });
    loser.conn.sendJson({
      type: 'match_over',
      winnerSlot,
      yourCoins: loser.profile.coins,
      reason
    });

    activeRooms.delete(room.roomId);
    connToRoom.delete(winner.conn.id);
    connToRoom.delete(loser.conn.id);
  }

  const server = http.createServer((req, res) => {
    if (req.url === '/api/health') {
      res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
      res.end(
        JSON.stringify({
          status: 'ok',
          activeRooms: activeRooms.size,
          waitingInQueue: waitingPlayer ? 1 : 0,
          registeredPlayers: profilesDb.size
        })
      );
      return;
    }

    const ips = getLocalWifiIps();
    const wsUrls = ips.map((ip) => `ws://${ip}:${PORT}/ws`).join('<br/>') || `ws://localhost:${PORT}/ws`;
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
    res.end(`<!DOCTYPE html>
<html lang="pt-BR">
<head><meta charset="utf-8"/><title>Sinuca Arena — Servidor Autoritativo 1v1</title>
<style>body{background:#081019;color:#e2e8f0;font-family:system-ui,sans-serif;padding:32px;max-width:720px;margin:auto}
.box{background:#131f2e;border:1px solid #10b981;border-radius:12px;padding:20px;margin-top:16px}
code{color:#34d399;font-size:16px}</style></head>
<body>
  <h1>Sinuca Arena — Servidor Autoritativo Anti-Cheat 1v1</h1>
  <div class="box">
    <p><strong>Status:</strong> Online • Aposta da Mesa: <strong>50 Moedas</strong> (Pote: <strong>100 Moedas</strong>)</p>
    <p><strong>Salas 1v1 ativas:</strong> ${activeRooms.size} • <strong>Na fila:</strong> ${waitingPlayer ? 1 : 0}</p>
    <p>No app Android (mesmo Wi-Fi), use o endereço WebSocket abaixo em <em>Jogar 1v1</em>:</p>
    <p><code>${wsUrls}</code></p>
  </div>
</body></html>`);
  });

  server.on('upgrade', (req, socket) => {
    const url = new URL(req.url ?? '/', `http://localhost:${PORT}`);
    if (url.pathname !== '/ws') {
      socket.destroy();
      return;
    }

    upgradeToWebSocket(req, socket, (conn) => {
      conn.onMessage = (msg) => {
        const type = String(msg.type ?? '');

        if (type === 'join_1v1') {
          const playerId = String(msg.playerId ?? conn.id).slice(0, 36);
          const playerName = String(msg.playerName ?? 'Jogador').slice(0, 20);
          const clientCoins = Number(msg.coins ?? 200);
          const profile = getOrCreateAuthoritativeProfile(playerId, playerName, clientCoins);

          if (profile.coins < BET_AMOUNT) {
            conn.sendJson({
              type: 'error',
              message: `Saldo insuficiente no servidor (${profile.coins} moedas). Necessário: ${BET_AMOUNT}.`
            });
            return;
          }

          const forceLevel = Math.max(1, Math.min(profile.maxAllowedForce, Number(msg.forceLevel ?? 3)));
          const spinLevel = Math.max(1, Math.min(profile.maxAllowedSpin, Number(msg.spinLevel ?? 2)));
          const tempoLevel = Math.max(1, Math.min(profile.maxAllowedTempo, Number(msg.tempoLevel ?? 3)));

          const qp: QueuedPlayer = { conn, profile, forceLevel, spinLevel, tempoLevel };

          if (waitingPlayer && waitingPlayer.conn.id !== conn.id && waitingPlayer.profile.playerId !== playerId) {
            const p0 = waitingPlayer;
            const p1 = qp;
            waitingPlayer = null;

            // Descontar aposta de 50 moedas de cada jogador de forma autoritativa
            p0.profile.coins -= BET_AMOUNT;
            p1.profile.coins -= BET_AMOUNT;
            saveProfilesDb();

            const board = createInitialBoard();
            const roomId = `room_${Date.now()}`;
            const room: MatchRoom = {
              roomId,
              players: [p0, p1],
              board,
              turnTimer: null,
              finished: false
            };

            activeRooms.set(roomId, room);
            connToRoom.set(p0.conn.id, { room, slot: 0 });
            connToRoom.set(p1.conn.id, { room, slot: 1 });

            const turnSec = turnSecondsFor(p0);
            const ballsArr = serializeBalls(board.balls);

            p0.conn.sendJson({
              type: 'match_start',
              roomId,
              yourSlot: 0,
              p0Name: p0.profile.playerName,
              p1Name: p1.profile.playerName,
              yourCoins: p0.profile.coins,
              currentTurn: 0,
              turnSeconds: turnSec,
              balls: ballsArr
            });
            p1.conn.sendJson({
              type: 'match_start',
              roomId,
              yourSlot: 1,
              p0Name: p0.profile.playerName,
              p1Name: p1.profile.playerName,
              yourCoins: p1.profile.coins,
              currentTurn: 0,
              turnSeconds: turnSec,
              balls: ballsArr
            });

            armRoomTurnTimer(room);
          } else {
            waitingPlayer = qp;
            conn.sendJson({
              type: 'waiting',
              message: 'Na fila 1v1 (50 moedas)! Aguardando oponente conectar...'
            });
          }
          return;
        }

        const ctx = connToRoom.get(conn.id);
        if (!ctx || ctx.room.finished) return;
        const { room, slot } = ctx;

        // Validar que é estritamente a vez deste jogador
        if (room.board.currentTurn !== slot) return;

        const opponentSlot: 0 | 1 = slot === 0 ? 1 : 0;
        const shooter = room.players[slot];
        const opponent = room.players[opponentSlot];

        if (type === 'aim') {
          const angle = Number(msg.angle ?? 0);
          if (Number.isFinite(angle)) {
            opponent.conn.sendJson({ type: 'opponent_aim', angle });
          }
          return;
        }

        if (type === 'place_cue') {
          const x = Number(msg.x ?? 230);
          const y = Number(msg.y ?? 250);
          if (Number.isFinite(x) && Number.isFinite(y) && placeCueBallAuthoritative(room.board, x, y)) {
            opponent.conn.sendJson({
              type: 'cue_placed',
              x: room.board.balls[0].x,
              y: room.board.balls[0].y
            });
          }
          return;
        }

        if (type === 'shoot') {
          const angle = Number(msg.angle ?? 0);
          const power = Math.max(0.04, Math.min(1.0, Number(msg.power ?? 0.5)));
          const spinX = Math.max(-1.0, Math.min(1.0, Number(msg.spinX ?? 0)));
          const spinY = Math.max(-1.0, Math.min(1.0, Number(msg.spinY ?? 0)));
          if (!Number.isFinite(angle)) return;

          if (room.turnTimer) clearTimeout(room.turnTimer);

          // 1. Transmitir início da animação validada
          const animMsg = {
            type: 'shot_broadcast',
            shooterSlot: slot,
            angle,
            power,
            spinX,
            spinY,
            forceLevel: shooter.forceLevel,
            spinLevel: shooter.spinLevel
          };
          shooter.conn.sendJson(animMsg);
          opponent.conn.sendJson(animMsg);

          // 2. Simular física completa no servidor de forma autoritativa
          const outcome = simulateAndJudgeShot(
            room.board,
            [room.players[0].profile.playerName, room.players[1].profile.playerName],
            angle,
            power,
            spinX,
            spinY,
            shooter.forceLevel,
            shooter.spinLevel
          );

          // 3. Sincronizar estado final autoritativo após o tempo da animação
          setTimeout(() => {
            if (room.finished) return;
            if (outcome.matchEnded && outcome.winnerSlot !== -1) {
              finishMatch(room, outcome.winnerSlot, outcome.banner);
              return;
            }

            const nextSec = turnSecondsFor(room.players[room.board.currentTurn]);
            const syncMsg = {
              type: 'turn_state',
              balls: serializeBalls(room.board.balls),
              currentTurn: room.board.currentTurn,
              p0Group: room.board.groups[0],
              p1Group: room.board.groups[1],
              ballInHand: room.board.ballInHand,
              isOpeningBreak: room.board.isOpeningBreak,
              turnSeconds: nextSec,
              banner: outcome.banner
            };
            room.players[0].conn.sendJson(syncMsg);
            room.players[1].conn.sendJson(syncMsg);
            armRoomTurnTimer(room);
          }, 2600);
        }
      };

      conn.onClose = () => {
        if (waitingPlayer?.conn.id === conn.id) {
          waitingPlayer = null;
        }
        const ctx = connToRoom.get(conn.id);
        if (ctx && !ctx.room.finished) {
          const winnerSlot: 0 | 1 = ctx.slot === 0 ? 1 : 0;
          finishMatch(ctx.room, winnerSlot, 'Oponente desconectou da partida (W.O.).');
        }
      };
    });
  });

  return server;
}

if (process.argv[1] && path.resolve(process.argv[1]) === __filename) {
  const srv = createArenaServer();
  let currentPort = PORT;

  const startListening = (portToTry: number) => {
    srv.listen(portToTry, '0.0.0.0');
  };

  srv.on('error', (err: NodeJS.ErrnoException) => {
    if (err.code === 'EADDRINUSE' && currentPort < PORT + 10) {
      console.warn(`Porta ${currentPort} já está em uso. Tentando porta ${currentPort + 1}...`);
      currentPort++;
      startListening(currentPort);
      return;
    }
    console.error('Erro ao iniciar servidor 1v1:', err.message);
    process.exit(1);
  });

  srv.on('listening', () => {
    const ips = getLocalWifiIps();
    console.log('========================================================');
    console.log('  SINUCA ARENA — Servidor Autoritativo Anti-Cheat 1v1');
    console.log(`  Painel local: http://localhost:${currentPort}`);
    for (const ip of ips) {
      console.log(`  URL para colocar no Celular (Wi-Fi): ws://${ip}:${currentPort}/ws`);
    }
    console.log('========================================================');
  });

  startListening(currentPort);
}
