/**
 * Motor de Física e Juiz Autoritativo de Bola 8 no Servidor (idêntico ao sinuca_core.cpp).
 * Garante que nenhum cliente modificado possa trapacear em moedas, força de taco ou posição de bolas.
 */

export type BallGroup = 'OPEN' | 'SOLIDS' | 'STRIPES';

export interface BallState {
  number: number;
  x: number;
  y: number;
  vx: number;
  vy: number;
  active: boolean;
}

export interface AuthoritativeBoard {
  balls: BallState[];
  currentTurn: 0 | 1;
  groups: [BallGroup, BallGroup];
  ballInHand: boolean;
  isOpeningBreak: boolean;
}

const TABLE_W = 1000;
const TABLE_H = 500;
const PLAY_MIN_X = 48;
const PLAY_MAX_X = TABLE_W - 48;
const PLAY_MIN_Y = 48;
const PLAY_MAX_Y = TABLE_H - 48;
const BALL_R = 13.8;
const ROLL_FRICTION = 98.0;
const SLIDE_DRAG = 0.09;
const E_BALL = 0.965;
const E_WALL = 0.83;

const POCKETS = [
  { x: PLAY_MIN_X - 4, y: PLAY_MIN_Y - 4, r: 21.0, mouth: 38.0 },
  { x: TABLE_W * 0.5, y: PLAY_MIN_Y - 7, r: 20.0, mouth: 34.0 },
  { x: PLAY_MAX_X + 4, y: PLAY_MIN_Y - 4, r: 21.0, mouth: 38.0 },
  { x: PLAY_MIN_X - 4, y: PLAY_MAX_Y + 4, r: 21.0, mouth: 38.0 },
  { x: TABLE_W * 0.5, y: PLAY_MAX_Y + 7, r: 20.0, mouth: 34.0 },
  { x: PLAY_MAX_X + 4, y: PLAY_MAX_Y + 4, r: 21.0, mouth: 38.0 }
];

function clamp(v: number, lo: number, hi: number): number {
  return Math.max(lo, Math.min(hi, v));
}

function isNearPocket(x: number, y: number): boolean {
  return POCKETS.some((p) => Math.hypot(x - p.x, y - p.y) < p.mouth);
}

function overlapsOthers(balls: BallState[], ignoreIdx: number, x: number, y: number): boolean {
  const minDist = BALL_R * 2 + 0.6;
  return balls.some(
    (b, idx) => idx !== ignoreIdx && b.active && Math.hypot(b.x - x, b.y - y) < minDist
  );
}

export function createInitialBoard(): AuthoritativeBoard {
  const balls: BallState[] = new Array(16);
  balls[0] = {
    number: 0,
    x: PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.23,
    y: TABLE_H * 0.5,
    vx: 0,
    vy: 0,
    active: true
  };

  const rackOrder = [1, 9, 2, 3, 8, 10, 11, 4, 12, 5, 6, 13, 14, 7, 15];
  const apexX = PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.72;
  const apexY = TABLE_H * 0.5;
  const rowStepX = BALL_R * 1.755;
  const colStepY = BALL_R * 2.04;

  let idx = 0;
  for (let row = 0; row < 5; row++) {
    for (let col = 0; col <= row; col++) {
      const num = rackOrder[idx++];
      balls[num] = {
        number: num,
        x: apexX + row * rowStepX,
        y: apexY + (col - row * 0.5) * colStepY,
        vx: 0,
        vy: 0,
        active: true
      };
    }
  }

  return {
    balls,
    currentTurn: 0,
    groups: ['OPEN', 'OPEN'],
    ballInHand: true,
    isOpeningBreak: true
  };
}

export function serializeBalls(balls: BallState[]): number[] {
  const arr: number[] = [];
  for (let i = 0; i < 16; i++) {
    const b = balls[i];
    arr.push(
      Number(b.x.toFixed(2)),
      Number(b.y.toFixed(2)),
      0,
      0,
      b.active ? 1 : 0
    );
  }
  return arr;
}

export function placeCueBallAuthoritative(
  board: AuthoritativeBoard,
  x: number,
  y: number
): boolean {
  if (!board.ballInHand) return false;
  const maxX = board.isOpeningBreak
    ? PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.26
    : PLAY_MAX_X - BALL_R - 2;
  const cx = clamp(x, PLAY_MIN_X + BALL_R + 2, maxX);
  const cy = clamp(y, PLAY_MIN_Y + BALL_R + 2, PLAY_MAX_Y - BALL_R - 2);

  if (isNearPocket(cx, cy) || overlapsOthers(board.balls, 0, cx, cy)) {
    return false;
  }

  board.balls[0].x = cx;
  board.balls[0].y = cy;
  board.balls[0].vx = 0;
  board.balls[0].vy = 0;
  board.balls[0].active = true;
  return true;
}

function respawnCueBall(balls: BallState[]): void {
  const baseX = PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.23;
  const baseY = TABLE_H * 0.5;
  for (let step = 0; step < 50; step++) {
    const offsetY = (step % 2 === 0 ? 1 : -1) * Math.floor(step / 2) * (BALL_R * 2.1);
    const cy = clamp(baseY + offsetY, PLAY_MIN_Y + BALL_R + 4, PLAY_MAX_Y - BALL_R - 4);
    if (!overlapsOthers(balls, 0, baseX, cy)) {
      balls[0] = { number: 0, x: baseX, y: cy, vx: 0, vy: 0, active: true };
      return;
    }
  }
  balls[0] = { number: 0, x: baseX, y: baseY, vx: 0, vy: 0, active: true };
}

export interface ShotOutcome {
  matchEnded: boolean;
  winnerSlot: 0 | 1 | -1;
  banner: string;
}

/**
 * Executa toda a física da tacada no servidor e aplica as regras oficiais de Bola 8.
 */
export function simulateAndJudgeShot(
  board: AuthoritativeBoard,
  playerNames: [string, string],
  angleRad: number,
  rawPower01: number,
  rawSpinX: number,
  rawSpinY: number,
  forceLevel: number,
  spinLevel: number
): ShotOutcome {
  const fLvl = clamp(Math.round(forceLevel), 1, 10);
  const sLvl = clamp(Math.round(spinLevel), 1, 10);

  const maxSpeed = 1040 + fLvl * 95;
  const maxSpinCap = 0.30 + sLvl * 0.075;
  const p = clamp(rawPower01, 0.03, 1.0);
  const speed = (0.09 + 0.91 * Math.pow(p, 1.22)) * maxSpeed;

  const cue = board.balls[0];
  cue.vx = Math.cos(angleRad) * speed;
  cue.vy = Math.sin(angleRad) * speed;

  let cueSpinX = clamp(rawSpinX, -1, 1) * maxSpinCap;
  const cueSpinY = clamp(rawSpinY, -1, 1) * maxSpinCap;
  let spinPending = true;
  let firstHitBall = -1;
  const pottedSet = new Set<number>();

  const dt = 1 / 240;
  for (let tick = 0; tick < 240 * 14; tick++) {
    let anyMoving = false;

    for (let i = 0; i < 16; i++) {
      const b = board.balls[i];
      if (!b.active) continue;
      if (b.vx === 0 && b.vy === 0) continue;
      anyMoving = true;

      b.x += b.vx * dt;
      b.y += b.vy * dt;

      const sp = Math.hypot(b.vx, b.vy);
      const decel = ROLL_FRICTION + sp * SLIDE_DRAG;
      const ns = Math.max(0, sp - decel * dt);
      if (ns < 2.2) {
        b.vx = 0;
        b.vy = 0;
      } else {
        b.vx *= ns / sp;
        b.vy *= ns / sp;
      }

      let fellInPocket = false;
      for (const pk of POCKETS) {
        const dx = pk.x - b.x;
        const dy = pk.y - b.y;
        const d = Math.hypot(dx, dy);
        if (d < pk.r) {
          fellInPocket = true;
          break;
        }
      }
      if (
        !fellInPocket &&
        (b.x < PLAY_MIN_X - 4 || b.x > PLAY_MAX_X + 4 || b.y < PLAY_MIN_Y - 4 || b.y > PLAY_MAX_Y + 4)
      ) {
        fellInPocket = true;
      }
      if (fellInPocket) {
        b.active = false;
        b.vx = 0;
        b.vy = 0;
        pottedSet.add(i);
        continue;
      }
      if (!b.active) continue;

      const nearP = isNearPocket(b.x, b.y);
      let hitWall = false;
      if (b.x < PLAY_MIN_X + BALL_R && (!nearP || b.x < PLAY_MIN_X - BALL_R * 1.5)) {
        b.x = PLAY_MIN_X + BALL_R;
        b.vx = Math.abs(b.vx) * E_WALL;
        b.vy = b.vy * E_WALL + (i === 0 ? cueSpinX * 140 : 0);
        hitWall = true;
      } else if (b.x > PLAY_MAX_X - BALL_R && (!nearP || b.x > PLAY_MAX_X + BALL_R * 1.5)) {
        b.x = PLAY_MAX_X - BALL_R;
        b.vx = -Math.abs(b.vx) * E_WALL;
        b.vy = b.vy * E_WALL - (i === 0 ? cueSpinX * 140 : 0);
        hitWall = true;
      }

      if (b.y < PLAY_MIN_Y + BALL_R && (!nearP || b.y < PLAY_MIN_Y - BALL_R * 1.5)) {
        b.y = PLAY_MIN_Y + BALL_R;
        b.vy = Math.abs(b.vy) * E_WALL;
        b.vx = b.vx * E_WALL - (i === 0 ? cueSpinX * 140 : 0);
        hitWall = true;
      } else if (b.y > PLAY_MAX_Y - BALL_R && (!nearP || b.y > PLAY_MAX_Y + BALL_R * 1.5)) {
        b.y = PLAY_MAX_Y - BALL_R;
        b.vy = -Math.abs(b.vy) * E_WALL;
        b.vx = b.vx * E_WALL + (i === 0 ? cueSpinX * 140 : 0);
        hitWall = true;
      }

      if (hitWall && i === 0) cueSpinX *= 0.45;
    }

    for (let i = 0; i < 16; i++) {
      const a = board.balls[i];
      if (!a.active) continue;
      for (let j = i + 1; j < 16; j++) {
        const b = board.balls[j];
        if (!b.active) continue;
        const dx = b.x - a.x;
        const dy = b.y - a.y;
        const dist = Math.hypot(dx, dy);
        if (dist >= BALL_R * 2 || dist < 1e-4) continue;

        const nx = dx / dist;
        const ny = dy / dist;
        const overlap = (BALL_R * 2 - dist) * 0.5;
        a.x -= nx * overlap;
        a.y -= ny * overlap;
        b.x += nx * overlap;
        b.y += ny * overlap;

        const vrel = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny;
        if (vrel <= 0) continue;

        const imp = vrel * (1 + E_BALL) * 0.5;
        a.vx -= imp * nx;
        a.vy -= imp * ny;
        b.vx += imp * nx;
        b.vy += imp * ny;

        if (firstHitBall === -1 && (i === 0 || j === 0)) {
          firstHitBall = i === 0 ? j : i;
        }
        if (i === 0 && spinPending) {
          a.vx += nx * cueSpinY * vrel * 0.58;
          a.vy += ny * cueSpinY * vrel * 0.58;
          spinPending = false;
        } else if (j === 0 && spinPending) {
          b.vx -= nx * cueSpinY * vrel * 0.58;
          b.vy -= ny * cueSpinY * vrel * 0.58;
          spinPending = false;
        }
      }
    }

    if (!anyMoving) break;
  }

  // Julgar resultado da tacada
  const shooter = board.currentTurn;
  const opponent: 0 | 1 = shooter === 0 ? 1 : 0;
  const wasBreak = board.isOpeningBreak;
  board.isOpeningBreak = false;
  board.ballInHand = false;

  const cuePotted = pottedSet.has(0);
  const eightPotted = pottedSet.has(8);
  if (cuePotted) {
    respawnCueBall(board.balls);
  }

  const pottedSolids = [1, 2, 3, 4, 5, 6, 7].filter((n) => pottedSet.has(n));
  const pottedStripes = [9, 10, 11, 12, 13, 14, 15].filter((n) => pottedSet.has(n));

  const countGroup = (g: BallGroup): number => {
    if (g === 'OPEN') return 7;
    const nums = g === 'SOLIDS' ? [1, 2, 3, 4, 5, 6, 7] : [9, 10, 11, 12, 13, 14, 15];
    return nums.filter((n) => board.balls[n].active).length;
  };

  const shooterGroup = board.groups[shooter];
  const remainingOwn = countGroup(shooterGroup);
  const pottedOwnCount =
    shooterGroup === 'SOLIDS'
      ? pottedSolids.length
      : shooterGroup === 'STRIPES'
        ? pottedStripes.length
        : 0;
  const wasShootingEight = shooterGroup !== 'OPEN' && remainingOwn === 0 && pottedOwnCount === 0;

  if (eightPotted) {
    if (wasShootingEight && !cuePotted && firstHitBall === 8) {
      return {
        matchEnded: true,
        winnerSlot: shooter,
        banner: `${playerNames[shooter]} encaçapou a Bola 8 legalmente!`
      };
    }
    return {
      matchEnded: true,
      winnerSlot: opponent,
      banner: `${playerNames[shooter]} derrubou a Bola 8 de forma ilegal!`
    };
  }

  let foulReason = '';
  if (cuePotted) foulReason = 'Branca caiu';
  else if (firstHitBall <= 0) foulReason = 'Nenhuma bola atingida';
  else if (shooterGroup === 'OPEN' && firstHitBall === 8 && !wasBreak) foulReason = 'Tocou na 8 primeiro';
  else if (shooterGroup === 'SOLIDS') {
    if (wasShootingEight && firstHitBall !== 8) foulReason = 'Precisava atingir a 8';
    else if (!wasShootingEight && (firstHitBall < 1 || firstHitBall > 7)) foulReason = 'Bola adversária atingida primeiro';
  } else if (shooterGroup === 'STRIPES') {
    if (wasShootingEight && firstHitBall !== 8) foulReason = 'Precisava atingir a 8';
    else if (!wasShootingEight && (firstHitBall < 9 || firstHitBall > 15)) foulReason = 'Bola adversária atingida primeiro';
  }

  if (foulReason) {
    board.currentTurn = opponent;
    board.ballInHand = true;
    return {
      matchEnded: false,
      winnerSlot: -1,
      banner: `Falta (${foulReason})! Bola na mão para ${playerNames[opponent]}.`
    };
  }

  if (board.groups[shooter] === 'OPEN' && !wasBreak) {
    if (pottedSolids.length > 0 && pottedStripes.length === 0) {
      board.groups[shooter] = 'SOLIDS';
      board.groups[opponent] = 'STRIPES';
    } else if (pottedStripes.length > 0 && pottedSolids.length === 0) {
      board.groups[shooter] = 'STRIPES';
      board.groups[opponent] = 'SOLIDS';
    } else if (pottedSolids.length > 0) {
      board.groups[shooter] = 'SOLIDS';
      board.groups[opponent] = 'STRIPES';
    }
  }

  const activeGrp = board.groups[shooter];
  const keptTurn = wasBreak
    ? pottedSolids.length > 0 || pottedStripes.length > 0
    : activeGrp === 'SOLIDS'
      ? pottedSolids.length > 0
      : activeGrp === 'STRIPES'
        ? pottedStripes.length > 0
        : pottedSolids.length > 0 || pottedStripes.length > 0;

  if (!keptTurn) {
    board.currentTurn = opponent;
    return {
      matchEnded: false,
      winnerSlot: -1,
      banner: `Vez de ${playerNames[opponent]}.`
    };
  }

  return {
    matchEnded: false,
    winnerSlot: -1,
    banner: `${playerNames[shooter]} encaçapou e continua jogando!`
  };
}
