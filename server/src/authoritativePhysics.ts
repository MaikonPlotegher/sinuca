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
const E_JAW = 0.72;

const POCKETS = [
  { x: PLAY_MIN_X - 4, y: PLAY_MIN_Y - 4, r: 21.5 },
  { x: TABLE_W * 0.5, y: PLAY_MIN_Y - 7, r: 20.5 },
  { x: PLAY_MAX_X + 4, y: PLAY_MIN_Y - 4, r: 21.5 },
  { x: PLAY_MIN_X - 4, y: PLAY_MAX_Y + 4, r: 21.5 },
  { x: TABLE_W * 0.5, y: PLAY_MAX_Y + 7, r: 20.5 },
  { x: PLAY_MAX_X + 4, y: PLAY_MAX_Y + 4, r: 21.5 }
];

const JAW_CORNERS = [
  { x: PLAY_MIN_X + 38.0, y: PLAY_MIN_Y - 2.0, r: 1.5 },
  { x: PLAY_MIN_X - 2.0, y: PLAY_MIN_Y + 38.0, r: 1.5 },
  { x: TABLE_W * 0.5 - 34.0, y: PLAY_MIN_Y - 2.0, r: 1.5 },
  { x: TABLE_W * 0.5 + 34.0, y: PLAY_MIN_Y - 2.0, r: 1.5 },
  { x: PLAY_MAX_X - 38.0, y: PLAY_MIN_Y - 2.0, r: 1.5 },
  { x: PLAY_MAX_X + 2.0, y: PLAY_MIN_Y + 38.0, r: 1.5 },
  { x: PLAY_MIN_X + 38.0, y: PLAY_MAX_Y + 2.0, r: 1.5 },
  { x: PLAY_MIN_X - 2.0, y: PLAY_MAX_Y - 38.0, r: 1.5 },
  { x: TABLE_W * 0.5 - 34.0, y: PLAY_MAX_Y + 2.0, r: 1.5 },
  { x: TABLE_W * 0.5 + 34.0, y: PLAY_MAX_Y + 2.0, r: 1.5 },
  { x: PLAY_MAX_X - 38.0, y: PLAY_MAX_Y + 2.0, r: 1.5 },
  { x: PLAY_MAX_X + 2.0, y: PLAY_MAX_Y - 38.0, r: 1.5 }
];

function clamp(v: number, lo: number, hi: number): number {
  return Math.max(lo, Math.min(hi, v));
}

function isInHorizontalRailSegment(x: number): boolean {
  const leftSeg = x >= PLAY_MIN_X + 38.0 && x <= TABLE_W * 0.5 - 34.0;
  const rightSeg = x >= TABLE_W * 0.5 + 34.0 && x <= PLAY_MAX_X - 38.0;
  return leftSeg || rightSeg;
}

function isInVerticalRailSegment(y: number): boolean {
  return y >= PLAY_MIN_Y + 38.0 && y <= PLAY_MAX_Y - 38.0;
}

function isNearPocket(x: number, y: number): boolean {
  return POCKETS.some((p) => Math.hypot(x - p.x, y - p.y) < p.r + 14.0);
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
    x: PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.24,
    y: TABLE_H * 0.5,
    vx: 0,
    vy: 0,
    active: true
  };

  const rackOrder = [1, 9, 2, 10, 8, 3, 4, 11, 5, 12, 13, 6, 14, 7, 15];
  const apexX = PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.71;
  const apexY = TABLE_H * 0.5;
  const rowStepX = BALL_R * 1.742;
  const colStepY = BALL_R * 2.015;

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
    : PLAY_MAX_X - BALL_R - 4;
  const cx = clamp(x, PLAY_MIN_X + BALL_R + 4, maxX);
  const cy = clamp(y, PLAY_MIN_Y + BALL_R + 4, PLAY_MAX_Y - BALL_R - 4);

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
  const baseX = PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.24;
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
 * Executa toda a física da tacada no servidor (480Hz + TOI + efeito gradual idêntico ao C++) e aplica as regras oficiais de Bola 8.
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

  let shotDirX = Math.cos(angleRad);
  let shotDirY = Math.sin(angleRad);

  const cue = board.balls[0];
  cue.vx = shotDirX * speed;
  cue.vy = shotDirY * speed;

  let cueSpinX = clamp(rawSpinX, -1, 1) * maxSpinCap;
  const cueSpinY = clamp(rawSpinY, -1, 1) * maxSpinCap;
  let cueSpinSpeed = cueSpinY * (320.0 + speed * 0.54);
  let storedSpinVx = 0;
  let storedSpinVy = 0;
  let spinPending = true;
  let spinActive = false;

  let firstHitBall = -1;
  const pottedSet = new Set<number>();

  const dt = 1 / 480;
  const minDist = BALL_R * 2;
  const minDistSq = minDist * minDist;

  for (let tick = 0; tick < 480 * 14; tick++) {
    let anyMoving = false;

    if (spinPending) {
      cueSpinSpeed *= Math.max(0, 1 - 0.25 * dt);
    }

    for (let i = 0; i < 16; i++) {
      const b = board.balls[i];
      if (!b.active) continue;

      if (i === 0 && spinActive) {
        const spinMag = Math.hypot(storedSpinVx, storedSpinVy);
        if (spinMag > 3.0) {
          const transfer = Math.min(spinMag, 1250.0 * dt);
          const ratio = transfer / spinMag;
          b.vx += storedSpinVx * ratio;
          b.vy += storedSpinVy * ratio;
          storedSpinVx -= storedSpinVx * ratio;
          storedSpinVy -= storedSpinVy * ratio;
          anyMoving = true;
        } else {
          spinActive = false;
          storedSpinVx = 0;
          storedSpinVy = 0;
        }
      }

      if (b.vx === 0 && b.vy === 0) continue;
      anyMoving = true;

      b.x += b.vx * dt;
      b.y += b.vy * dt;

      const sp = Math.hypot(b.vx, b.vy);
      const decel = ROLL_FRICTION + sp * SLIDE_DRAG;
      const ns = Math.max(0, sp - decel * dt);
      if (ns < 1.3) {
        b.vx = 0;
        b.vy = 0;
      } else {
        b.vx *= ns / sp;
        b.vy *= ns / sp;
      }

      let capturedPocketIdx = -1;
      for (let pIdx = 0; pIdx < POCKETS.length; pIdx++) {
        const pk = POCKETS[pIdx];
        const dx = pk.x - b.x;
        const dy = pk.y - b.y;
        if (dx * dx + dy * dy < pk.r * pk.r) {
          capturedPocketIdx = pIdx;
          break;
        }
      }

      if (
        capturedPocketIdx === -1 &&
        (b.x < PLAY_MIN_X - 4 || b.x > PLAY_MAX_X + 4 || b.y < PLAY_MIN_Y - 4 || b.y > PLAY_MAX_Y + 4)
      ) {
        let bestDistSq = 1e9;
        for (let pIdx = 0; pIdx < POCKETS.length; pIdx++) {
          const dx = POCKETS[pIdx].x - b.x;
          const dy = POCKETS[pIdx].y - b.y;
          const dSq = dx * dx + dy * dy;
          if (dSq < bestDistSq) {
            bestDistSq = dSq;
            capturedPocketIdx = pIdx;
          }
        }
      }

      if (capturedPocketIdx !== -1) {
        b.active = false;
        b.vx = 0;
        b.vy = 0;
        b.x = POCKETS[capturedPocketIdx].x;
        b.y = POCKETS[capturedPocketIdx].y;
        pottedSet.add(i);
        continue;
      }

      let hitWall = false;
      const sideKick = i === 0 ? cueSpinX * (185.0 + sp * 0.26) : 0;

      if (isInVerticalRailSegment(b.y)) {
        if (b.x < PLAY_MIN_X + BALL_R) {
          b.x = PLAY_MIN_X + BALL_R;
          b.vx = Math.abs(b.vx) * E_WALL;
          b.vy = b.vy * E_WALL + sideKick;
          hitWall = true;
        } else if (b.x > PLAY_MAX_X - BALL_R) {
          b.x = PLAY_MAX_X - BALL_R;
          b.vx = -Math.abs(b.vx) * E_WALL;
          b.vy = b.vy * E_WALL - sideKick;
          hitWall = true;
        }
      }

      if (isInHorizontalRailSegment(b.x)) {
        if (b.y < PLAY_MIN_Y + BALL_R) {
          b.y = PLAY_MIN_Y + BALL_R;
          b.vy = Math.abs(b.vy) * E_WALL;
          b.vx = b.vx * E_WALL - sideKick;
          hitWall = true;
        } else if (b.y > PLAY_MAX_Y - BALL_R) {
          b.y = PLAY_MAX_Y - BALL_R;
          b.vy = -Math.abs(b.vy) * E_WALL;
          b.vx = b.vx * E_WALL + sideKick;
          hitWall = true;
        }
      }

      for (const jaw of JAW_CORNERS) {
        const dx = b.x - jaw.x;
        const dy = b.y - jaw.y;
        const jawMin = BALL_R + jaw.r;
        const distSq = dx * dx + dy * dy;
        if (distSq < jawMin * jawMin && distSq > 1e-5) {
          const dist = Math.sqrt(distSq);
          const nx = dx / dist;
          const ny = dy / dist;
          b.x = jaw.x + nx * jawMin;
          b.y = jaw.y + ny * jawMin;
          const vn = b.vx * nx + b.vy * ny;
          if (vn < 0) {
            b.vx -= (1 + E_JAW) * vn * nx;
            b.vy -= (1 + E_JAW) * vn * ny;
            hitWall = true;
          }
        }
      }

      if (hitWall && i === 0) {
        cueSpinX *= 0.45;
        const nSp = Math.hypot(b.vx, b.vy);
        if (nSp > 5.0) {
          shotDirX = b.vx / nSp;
          shotDirY = b.vy / nSp;
        }
      }
    }

    for (let pass = 0; pass < 2; pass++) {
      for (let i = 0; i < 16; i++) {
        const a = board.balls[i];
        if (!a.active) continue;
        for (let j = i + 1; j < 16; j++) {
          const b = board.balls[j];
          if (!b.active) continue;
          let dx = b.x - a.x;
          let dy = b.y - a.y;
          let distSq = dx * dx + dy * dy;
          if (distSq >= minDistSq || distSq < 1e-6) continue;

          const rvx = a.vx - b.vx;
          const rvy = a.vy - b.vy;
          const rSpeedSq = rvx * rvx + rvy * rvy;
          let rewindT = 0;

          if (pass === 0 && rSpeedSq > 25.0) {
            const bCoef = dx * rvx + dy * rvy;
            if (bCoef > 0) {
              const disc = bCoef * bCoef - rSpeedSq * (distSq - minDistSq);
              if (disc >= 0) {
                rewindT = clamp((-bCoef + Math.sqrt(disc)) / rSpeedSq, 0, dt);
                a.x -= a.vx * rewindT;
                a.y -= a.vy * rewindT;
                b.x -= b.vx * rewindT;
                b.y -= b.vy * rewindT;
                dx = b.x - a.x;
                dy = b.y - a.y;
                distSq = dx * dx + dy * dy;
              }
            }
          }

          const dist = Math.sqrt(Math.max(1e-6, distSq));
          const nx = dx / dist;
          const ny = dy / dist;

          if (dist < minDist) {
            const overlap = (minDist - dist) * 0.502;
            a.x -= nx * overlap;
            a.y -= ny * overlap;
            b.x += nx * overlap;
            b.y += ny * overlap;
          }

          const vrel = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny;
          if (vrel <= 0) continue;

          const imp = vrel * (1 + E_BALL) * 0.5;
          a.vx -= imp * nx;
          a.vy -= imp * ny;
          b.vx += imp * nx;
          b.vy += imp * ny;

          if (rewindT > 0) {
            a.x += a.vx * rewindT;
            a.y += a.vy * rewindT;
            b.x += b.vx * rewindT;
            b.y += b.vy * rewindT;
          }

          if (firstHitBall === -1 && (i === 0 || j === 0)) {
            firstHitBall = i === 0 ? j : i;
          }

          if ((i === 0 || j === 0) && spinPending) {
            storedSpinVx = shotDirX * cueSpinSpeed;
            storedSpinVy = shotDirY * cueSpinSpeed;
            spinActive = Math.abs(cueSpinSpeed) > 4.0;
            spinPending = false;
          }
        }
      }
    }

    if (!anyMoving && !spinActive) break;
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
