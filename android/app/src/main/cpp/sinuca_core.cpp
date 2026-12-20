#include <jni.h>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <string>
#include <algorithm>
#include <array>

namespace {

constexpr float TABLE_W = 1000.0f;
constexpr float TABLE_H = 500.0f;
constexpr float RAIL_MARGIN = 48.0f;
constexpr float PLAY_MIN_X = RAIL_MARGIN;
constexpr float PLAY_MAX_X = TABLE_W - RAIL_MARGIN;
constexpr float PLAY_MIN_Y = RAIL_MARGIN;
constexpr float PLAY_MAX_Y = TABLE_H - RAIL_MARGIN;
constexpr float BALL_R = 13.8f;

// Física de esfera rígida com giro 3D (deslizamento -> rolamento no pano, estilo 8 Ball Pool)
constexpr float MU_SLIDE = 440.0f;      // Atrito de deslizamento pano-bola (fecha slip v - w)
constexpr float ROLL_DECEL = 152.0f;    // Resistência de rolamento puro no feltro profissional
constexpr float AIR_DRAG = 0.135f;      // Arrasto proporcional à velocidade
constexpr float SWIRL_DECEL = 185.0f;   // Desgaste natural do efeito lateral (side english)
constexpr float E_BALL = 0.958f;
constexpr float BALL_THROW = 0.032f;
constexpr float E_WALL = 0.80f;
constexpr float E_JAW = 0.70f;
constexpr int NUM_BALLS = 16;

struct Pocket {
    float x;
    float y;
    float captureRadius;
};

constexpr std::array<Pocket, 6> POCKETS = {{
    {PLAY_MIN_X - 4.0f, PLAY_MIN_Y - 4.0f, 21.5f},
    {TABLE_W * 0.5f,    PLAY_MIN_Y - 7.0f, 20.5f},
    {PLAY_MAX_X + 4.0f, PLAY_MIN_Y - 4.0f, 21.5f},
    {PLAY_MIN_X - 4.0f, PLAY_MAX_Y + 4.0f, 21.5f},
    {TABLE_W * 0.5f,    PLAY_MAX_Y + 7.0f, 20.5f},
    {PLAY_MAX_X + 4.0f, PLAY_MAX_Y + 4.0f, 21.5f}
}};

struct JawCorner {
    float x;
    float y;
    float r;
};

constexpr std::array<JawCorner, 12> JAW_CORNERS = {{
    {PLAY_MIN_X + 38.0f, PLAY_MIN_Y - 2.0f, 1.5f},
    {PLAY_MIN_X - 2.0f,  PLAY_MIN_Y + 38.0f, 1.5f},
    {TABLE_W * 0.5f - 34.0f, PLAY_MIN_Y - 2.0f, 1.5f},
    {TABLE_W * 0.5f + 34.0f, PLAY_MIN_Y - 2.0f, 1.5f},
    {PLAY_MAX_X - 38.0f, PLAY_MIN_Y - 2.0f, 1.5f},
    {PLAY_MAX_X + 2.0f,  PLAY_MIN_Y + 38.0f, 1.5f},
    {PLAY_MIN_X + 38.0f, PLAY_MAX_Y + 2.0f, 1.5f},
    {PLAY_MIN_X - 2.0f,  PLAY_MAX_Y - 38.0f, 1.5f},
    {TABLE_W * 0.5f - 34.0f, PLAY_MAX_Y + 2.0f, 1.5f},
    {TABLE_W * 0.5f + 34.0f, PLAY_MAX_Y + 2.0f, 1.5f},
    {PLAY_MAX_X - 38.0f, PLAY_MAX_Y + 2.0f, 1.5f},
    {PLAY_MAX_X + 2.0f,  PLAY_MAX_Y - 38.0f, 1.5f}
}};

struct Ball {
    int number;
    float x;
    float y;
    float vx;
    float vy;
    float wx; // velocidade superficial de rolamento no eixo X (wx == vx em rolamento puro)
    float wy; // velocidade superficial de rolamento no eixo Y (wy == vy em rolamento puro)
    float wz; // giro lateral (side english) em velocidade tangencial
    bool active;
};

struct StepTelemetry {
    int ballHitImpact = 0;
    int railHitImpact = 0;
    bool pocketed = false;
};

struct EngineState {
    std::array<Ball, NUM_BALLS> balls;
    bool cuePreImpact = false;
    int firstHitBall = -1;
    uint32_t pottedMaskThisShot = 0;
    int railHitsThisShot = 0;
    std::array<int, NUM_BALLS> pottedPocketIndex;
};

EngineState gState;

bool isInHorizontalRailSegment(float x) {
    bool leftSeg = (x >= PLAY_MIN_X + 38.0f && x <= TABLE_W * 0.5f - 34.0f);
    bool rightSeg = (x >= TABLE_W * 0.5f + 34.0f && x <= PLAY_MAX_X - 38.0f);
    return leftSeg || rightSeg;
}

bool isInVerticalRailSegment(float y) {
    return (y >= PLAY_MIN_Y + 38.0f && y <= PLAY_MAX_Y - 38.0f);
}

bool isNearAnyPocket(float x, float y) {
    for (const auto& p : POCKETS) {
        float dx = x - p.x;
        float dy = y - p.y;
        if (dx * dx + dy * dy < (p.captureRadius + 14.0f) * (p.captureRadius + 14.0f)) {
            return true;
        }
    }
    return false;
}

bool overlapsOtherBalls(int ignoreIdx, float x, float y) {
    const float minDist = BALL_R * 2.0f + 0.6f;
    for (int i = 0; i < NUM_BALLS; ++i) {
        if (i == ignoreIdx || !gState.balls[i].active) continue;
        float dx = gState.balls[i].x - x;
        float dy = gState.balls[i].y - y;
        if (dx * dx + dy * dy < minDist * minDist) {
            return true;
        }
    }
    return false;
}

void setupStandardRack(bool includeCueBall) {
    if (includeCueBall) {
        gState.balls[0] = {0, PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.24f, TABLE_H * 0.5f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, true};
    } else {
        gState.balls[0].vx = 0.0f;
        gState.balls[0].vy = 0.0f;
        gState.balls[0].wx = 0.0f;
        gState.balls[0].wy = 0.0f;
        gState.balls[0].wz = 0.0f;
    }

    const int rackOrder[15] = {
        1,
        9, 2,
        10, 8, 3,
        4, 11, 5, 12,
        13, 6, 14, 7, 15
    };

    const float apexX = PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.71f;
    const float apexY = TABLE_H * 0.5f;
    const float rowStepX = BALL_R * 1.742f;
    const float colStepY = BALL_R * 2.015f;

    int idx = 0;
    for (int row = 0; row < 5; ++row) {
        for (int col = 0; col <= row; ++col) {
            int ballNum = rackOrder[idx++];
            float bx = apexX + row * rowStepX;
            float by = apexY + (col - row * 0.5f) * colStepY;
            gState.balls[ballNum] = {ballNum, bx, by, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, true};
        }
    }

    gState.cuePreImpact = false;
    gState.firstHitBall = -1;
    gState.pottedMaskThisShot = 0;
    gState.railHitsThisShot = 0;
    gState.pottedPocketIndex.fill(-1);
}

// ================= SHA-256 & HMAC Nativo =================

struct Sha256Ctx {
    uint32_t state[8];
    uint64_t bitlen;
    uint8_t data[64];
    size_t datalen;
};

constexpr uint32_t K256[64] = {
    0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
    0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
    0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
    0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
    0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
    0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
    0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
    0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2
};

inline uint32_t rotr(uint32_t x, uint32_t n) { return (x >> n) | (x << (32 - n)); }

void sha256Transform(Sha256Ctx& ctx, const uint8_t data[64]) {
    uint32_t m[64];
    for (int i = 0, j = 0; i < 16; ++i, j += 4) {
        m[i] = (uint32_t(data[j]) << 24) | (uint32_t(data[j + 1]) << 16) |
               (uint32_t(data[j + 2]) << 8) | uint32_t(data[j + 3]);
    }
    for (int i = 16; i < 64; ++i) {
        uint32_t s0 = rotr(m[i - 15], 7) ^ rotr(m[i - 15], 18) ^ (m[i - 15] >> 3);
        uint32_t s1 = rotr(m[i - 2], 17) ^ rotr(m[i - 2], 19) ^ (m[i - 2] >> 10);
        m[i] = m[i - 16] + s0 + m[i - 7] + s1;
    }

    uint32_t a = ctx.state[0], b = ctx.state[1], c = ctx.state[2], d = ctx.state[3];
    uint32_t e = ctx.state[4], f = ctx.state[5], g = ctx.state[6], h = ctx.state[7];

    for (int i = 0; i < 64; ++i) {
        uint32_t S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
        uint32_t ch = (e & f) ^ ((~e) & g);
        uint32_t temp1 = h + S1 + ch + K256[i] + m[i];
        uint32_t S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
        uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
        uint32_t temp2 = S0 + maj;

        h = g; g = f; f = e; e = d + temp1;
        d = c; c = b; b = a; a = temp1 + temp2;
    }

    ctx.state[0] += a; ctx.state[1] += b; ctx.state[2] += c; ctx.state[3] += d;
    ctx.state[4] += e; ctx.state[5] += f; ctx.state[6] += g; ctx.state[7] += h;
}

void sha256Init(Sha256Ctx& ctx) {
    ctx.datalen = 0;
    ctx.bitlen = 0;
    ctx.state[0] = 0x6a09e667; ctx.state[1] = 0xbb67ae85;
    ctx.state[2] = 0x3c6ef372; ctx.state[3] = 0xa54ff53a;
    ctx.state[4] = 0x510e527f; ctx.state[5] = 0x9b05688c;
    ctx.state[6] = 0x1f83d9ab; ctx.state[7] = 0x5be0cd19;
}

void sha256Update(Sha256Ctx& ctx, const uint8_t* data, size_t len) {
    for (size_t i = 0; i < len; ++i) {
        ctx.data[ctx.datalen++] = data[i];
        if (ctx.datalen == 64) {
            sha256Transform(ctx, ctx.data);
            ctx.bitlen += 512;
            ctx.datalen = 0;
        }
    }
}

void sha256Final(Sha256Ctx& ctx, uint8_t hash[32]) {
    size_t i = ctx.datalen;
    if (ctx.datalen < 56) {
        ctx.data[i++] = 0x80;
        while (i < 56) ctx.data[i++] = 0x00;
    } else {
        ctx.data[i++] = 0x80;
        while (i < 64) ctx.data[i++] = 0x00;
        sha256Transform(ctx, ctx.data);
        std::memset(ctx.data, 0, 56);
    }

    ctx.bitlen += ctx.datalen * 8;
    ctx.data[63] = uint8_t(ctx.bitlen);
    ctx.data[62] = uint8_t(ctx.bitlen >> 8);
    ctx.data[61] = uint8_t(ctx.bitlen >> 16);
    ctx.data[60] = uint8_t(ctx.bitlen >> 24);
    ctx.data[59] = uint8_t(ctx.bitlen >> 32);
    ctx.data[58] = uint8_t(ctx.bitlen >> 40);
    ctx.data[57] = uint8_t(ctx.bitlen >> 48);
    ctx.data[56] = uint8_t(ctx.bitlen >> 56);
    sha256Transform(ctx, ctx.data);

    for (int j = 0; j < 4; ++j) {
        for (int k = 0; k < 8; ++k) {
            hash[j + k * 4] = uint8_t((ctx.state[k] >> (24 - j * 8)) & 0xff);
        }
    }
}

std::string computeWalletHmacHex(const std::string& message) {
    const uint8_t maskedKey[32] = {
        0xf6,0xcc,0xcb,0xd0,0xc6,0xc4,0xfa,0xe4,0xd7,0xc0,0xcb,0xc4,0x95,0x97,0x97,0x93,
        0xee,0xc0,0xdc,0xf3,0xc4,0xd0,0xc9,0xd1,0xfa,0xf6,0xc0,0xc6,0x94,0x9c,0x9d,0x84
    };
    uint8_t keyBlock[64] = {0};
    for (int i = 0; i < 32; ++i) keyBlock[i] = maskedKey[i] ^ 0xA5;

    uint8_t oKeyPad[64], iKeyPad[64];
    for (int i = 0; i < 64; ++i) {
        oKeyPad[i] = keyBlock[i] ^ 0x5c;
        iKeyPad[i] = keyBlock[i] ^ 0x36;
    }

    uint8_t innerHash[32];
    Sha256Ctx innerCtx;
    sha256Init(innerCtx);
    sha256Update(innerCtx, iKeyPad, 64);
    sha256Update(innerCtx, reinterpret_cast<const uint8_t*>(message.data()), message.size());
    sha256Final(innerCtx, innerHash);

    uint8_t finalHash[32];
    Sha256Ctx outerCtx;
    sha256Init(outerCtx);
    sha256Update(outerCtx, oKeyPad, 64);
    sha256Update(outerCtx, innerHash, 32);
    sha256Final(outerCtx, finalHash);

    static const char hexChars[] = "0123456789abcdef";
    std::string out;
    out.reserve(64);
    for (int i = 0; i < 32; ++i) {
        out.push_back(hexChars[(finalHash[i] >> 4) & 0x0f]);
        out.push_back(hexChars[finalHash[i] & 0x0f]);
    }
    return out;
}

StepTelemetry stepSubframe(float dt) {
    StepTelemetry tel;

    for (int i = 0; i < NUM_BALLS; ++i) {
        Ball& b = gState.balls[i];
        if (!b.active) continue;

        if (b.vx == 0.0f && b.vy == 0.0f && b.wx == 0.0f && b.wy == 0.0f && b.wz == 0.0f) {
            continue;
        }

        // 1. Atrito pano-bola estilo 8 Ball Pool:
        // Antes do 1º impacto da branca: velocidade linear previsível (força não é "comida" pelo backspin)
        // enquanto o giro (wx, wy) desgasta gradualmente no pano conforme a distância/tempo até a bola!
        float sx = b.vx - b.wx;
        float sy = b.vy - b.wy;
        float slip = std::sqrt(sx * sx + sy * sy);

        if (i == 0 && gState.cuePreImpact) {
            float speed0 = std::sqrt(b.vx * b.vx + b.vy * b.vy);
            if (speed0 > 0.0f) {
                float decel = (ROLL_DECEL + 38.0f + speed0 * AIR_DRAG) * dt;
                float newSpeed = std::max(0.0f, speed0 - decel);
                if (newSpeed < 1.2f) {
                    b.vx = 0.0f;
                    b.vy = 0.0f;
                } else {
                    float ratio = newSpeed / speed0;
                    b.vx *= ratio;
                    b.vy *= ratio;
                }
            }
            sx = b.vx - b.wx;
            sy = b.vy - b.wy;
            slip = std::sqrt(sx * sx + sy * sy);
            if (slip > 1.5f) {
                float wear = std::min(slip, 960.0f * dt);
                b.wx += (sx / slip) * wear;
                b.wy += (sy / slip) * wear;
            } else {
                b.wx = b.vx;
                b.wy = b.vy;
            }
        } else if (slip > 1.5f) {
            float closeStep = std::min(slip, 3.8f * MU_SLIDE * dt);
            float ux = sx / slip;
            float uy = sy / slip;
            b.vx -= ux * (closeStep * (2.65f / 7.0f));
            b.vy -= uy * (closeStep * (2.65f / 7.0f));
            b.wx += ux * (closeStep * (4.35f / 7.0f));
            b.wy += uy * (closeStep * (4.35f / 7.0f));

            float airFactor = std::max(0.0f, 1.0f - AIR_DRAG * dt);
            float spinFade = std::max(0.0f, 1.0f - 0.14f * dt);
            b.vx *= airFactor;
            b.vy *= airFactor;
            b.wx *= spinFade;
            b.wy *= spinFade;
        } else {
            float speed0 = std::sqrt(b.vx * b.vx + b.vy * b.vy);
            if (speed0 > 0.0f) {
                float decel = (ROLL_DECEL + speed0 * AIR_DRAG) * dt;
                float newSpeed = std::max(0.0f, speed0 - decel);
                if (newSpeed < 1.2f) {
                    b.vx = 0.0f;
                    b.vy = 0.0f;
                } else {
                    float ratio = newSpeed / speed0;
                    b.vx *= ratio;
                    b.vy *= ratio;
                }
            }
            b.wx = b.vx;
            b.wy = b.vy;
        }

        // Desgaste do giro lateral (side english) no pano
        if (std::abs(b.wz) <= SWIRL_DECEL * dt) {
            b.wz = 0.0f;
        } else {
            b.wz -= std::copysign(SWIRL_DECEL * dt, b.wz);
        }

        float speed = std::sqrt(b.vx * b.vx + b.vy * b.vy);
        float wMag = std::sqrt(b.wx * b.wx + b.wy * b.wy);
        if (speed < 1.2f && wMag < 3.5f) {
            b.vx = 0.0f;
            b.vy = 0.0f;
            b.wx = 0.0f;
            b.wy = 0.0f;
            b.wz = 0.0f;
            continue;
        }

        b.x += b.vx * dt;
        b.y += b.vy * dt;

        // 2. Captura nas 6 caçapas + garantia se cruzar a abertura
        int capturedPocketIdx = -1;
        for (int pIdx = 0; pIdx < 6; ++pIdx) {
            const auto& p = POCKETS[pIdx];
            float dx = p.x - b.x;
            float dy = p.y - b.y;
            if (dx * dx + dy * dy < p.captureRadius * p.captureRadius) {
                capturedPocketIdx = pIdx;
                break;
            }
        }

        if (capturedPocketIdx == -1 &&
            (b.x < PLAY_MIN_X - 4.0f || b.x > PLAY_MAX_X + 4.0f ||
             b.y < PLAY_MIN_Y - 4.0f || b.y > PLAY_MAX_Y + 4.0f)) {
            float bestDistSq = 1e9f;
            for (int pIdx = 0; pIdx < 6; ++pIdx) {
                float dx = POCKETS[pIdx].x - b.x;
                float dy = POCKETS[pIdx].y - b.y;
                float dSq = dx * dx + dy * dy;
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    capturedPocketIdx = pIdx;
                }
            }
        }

        if (capturedPocketIdx != -1) {
            b.active = false;
            b.vx = 0.0f;
            b.vy = 0.0f;
            b.wx = 0.0f;
            b.wy = 0.0f;
            b.wz = 0.0f;
            b.x = POCKETS[capturedPocketIdx].x;
            b.y = POCKETS[capturedPocketIdx].y;
            gState.pottedPocketIndex[i] = capturedPocketIdx;
            gState.pottedMaskThisShot |= (1u << i);
            tel.pocketed = true;
            continue;
        }

        // 3. Tabelas retas com efeito lateral físico (wz morde a borracha na direção correta!)
        bool hitWall = false;
        if (isInVerticalRailSegment(b.y)) {
            if (b.x < PLAY_MIN_X + BALL_R) {
                float vn = std::abs(b.vx);
                float eng = b.wz * (0.28f + 0.16f * std::min(1.0f, vn / 600.0f));
                b.x = PLAY_MIN_X + BALL_R;
                b.vx = vn * E_WALL;
                b.vy = b.vy * 0.88f - eng;
                b.wx *= -0.38f;
                b.wy *= 0.88f;
                b.wz *= 0.42f;
                hitWall = true;
            } else if (b.x > PLAY_MAX_X - BALL_R) {
                float vn = std::abs(b.vx);
                float eng = b.wz * (0.28f + 0.16f * std::min(1.0f, vn / 600.0f));
                b.x = PLAY_MAX_X - BALL_R;
                b.vx = -vn * E_WALL;
                b.vy = b.vy * 0.88f + eng;
                b.wx *= -0.38f;
                b.wy *= 0.88f;
                b.wz *= 0.42f;
                hitWall = true;
            }
        }

        if (isInHorizontalRailSegment(b.x)) {
            if (b.y < PLAY_MIN_Y + BALL_R) {
                float vn = std::abs(b.vy);
                float eng = b.wz * (0.28f + 0.16f * std::min(1.0f, vn / 600.0f));
                b.y = PLAY_MIN_Y + BALL_R;
                b.vy = vn * E_WALL;
                b.vx = b.vx * 0.88f + eng;
                b.wy *= -0.38f;
                b.wx *= 0.88f;
                b.wz *= 0.42f;
                hitWall = true;
            } else if (b.y > PLAY_MAX_Y - BALL_R) {
                float vn = std::abs(b.vy);
                float eng = b.wz * (0.28f + 0.16f * std::min(1.0f, vn / 600.0f));
                b.y = PLAY_MAX_Y - BALL_R;
                b.vy = -vn * E_WALL;
                b.vx = b.vx * 0.88f - eng;
                b.wy *= -0.38f;
                b.wx *= 0.88f;
                b.wz *= 0.42f;
                hitWall = true;
            }
        }

        // 4. Quinas suaves das caçapas
        for (const auto& jaw : JAW_CORNERS) {
            float dx = b.x - jaw.x;
            float dy = b.y - jaw.y;
            float minDist = BALL_R + jaw.r;
            float distSq = dx * dx + dy * dy;
            if (distSq < minDist * minDist && distSq > 1e-5f) {
                float dist = std::sqrt(distSq);
                float nx = dx / dist;
                float ny = dy / dist;
                b.x = jaw.x + nx * minDist;
                b.y = jaw.y + ny * minDist;
                float vn = b.vx * nx + b.vy * ny;
                if (vn < 0.0f) {
                    b.vx -= (1.0f + E_JAW) * vn * nx;
                    b.vy -= (1.0f + E_JAW) * vn * ny;
                    b.wx *= 0.65f;
                    b.wy *= 0.65f;
                    b.wz *= 0.50f;
                    hitWall = true;
                }
            }
        }

        if (hitWall) {
            if (i == 0) gState.cuePreImpact = false;
            gState.railHitsThisShot++;
            tel.railHitImpact = std::max(tel.railHitImpact, std::min(255, int(speed * 0.22f)));
        }
    }

    // 5. Colisão bola-bola com Time-of-Impact (TOI) + conservação de giro (wx, wy) + throw tangencial
    const float minDist = BALL_R * 2.0f;
    const float minDistSq = minDist * minDist;

    for (int pass = 0; pass < 2; ++pass) {
        for (int i = 0; i < NUM_BALLS; ++i) {
            Ball& a = gState.balls[i];
            if (!a.active) continue;
            for (int j = i + 1; j < NUM_BALLS; ++j) {
                Ball& b = gState.balls[j];
                if (!b.active) continue;

                float dx = b.x - a.x;
                float dy = b.y - a.y;
                float distSq = dx * dx + dy * dy;
                if (distSq >= minDistSq || distSq < 1e-6f) continue;

                float rvx = a.vx - b.vx;
                float rvy = a.vy - b.vy;
                float rSpeedSq = rvx * rvx + rvy * rvy;

                float nx, ny;
                float rewindT = 0.0f;

                if (pass == 0 && rSpeedSq > 25.0f) {
                    float bCoef = dx * rvx + dy * rvy;
                    if (bCoef > 0.0f) {
                        float disc = bCoef * bCoef - rSpeedSq * (distSq - minDistSq);
                        if (disc >= 0.0f) {
                            rewindT = std::clamp((-bCoef + std::sqrt(disc)) / rSpeedSq, 0.0f, dt);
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

                float dist = std::sqrt(std::max(1e-6f, distSq));
                nx = dx / dist;
                ny = dy / dist;

                if (dist < minDist) {
                    float overlap = (minDist - dist) * 0.502f;
                    a.x -= nx * overlap;
                    a.y -= ny * overlap;
                    b.x += nx * overlap;
                    b.y += ny * overlap;
                }

                float vrel = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny;
                if (vrel <= 0.0f) continue;

                float impulse = vrel * (1.0f + E_BALL) * 0.5f;
                a.vx -= impulse * nx;
                a.vy -= impulse * ny;
                b.vx += impulse * nx;
                b.vy += impulse * ny;

                // Atrito tangencial sutil bola-bola (throw realista)
                float tx = -ny;
                float ty = nx;
                float vRelTan = (a.vx - b.vx) * tx + (a.vy - b.vy) * ty - (a.wz + b.wz) * 0.35f;
                float maxThrow = impulse * 0.055f;
                float throwImp = std::clamp(-vRelTan * BALL_THROW, -maxThrow, maxThrow);
                a.vx += throwImp * tx;
                a.vy += throwImp * ty;
                b.vx -= throwImp * tx;
                b.vy -= throwImp * ty;

                // A rotação horizontal (wx, wy) permanece na bola com mínima perda (~3%) de impacto!
                a.wx *= 0.97f;
                a.wy *= 0.97f;
                b.wx *= 0.97f;
                b.wy *= 0.97f;
                a.wz *= 0.88f;
                b.wz *= 0.88f;

                if (rewindT > 0.0f) {
                    a.x += a.vx * rewindT;
                    a.y += a.vy * rewindT;
                    b.x += b.vx * rewindT;
                    b.y += b.vy * rewindT;
                }

                if (i == 0 || j == 0) {
                    gState.cuePreImpact = false;
                    if (gState.firstHitBall == -1) {
                        gState.firstHitBall = (i == 0) ? j : i;
                    }
                }

                tel.ballHitImpact = std::max(tel.ballHitImpact, std::min(255, int(vrel * 0.24f)));
            }
        }
    }

    return tel;
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeResetRack(
        JNIEnv* /*env*/, jobject /*thiz*/, jboolean keepCueBall) {
    setupStandardRack(!keepCueBall || !gState.balls[0].active);
}

JNIEXPORT jboolean JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeRespawnCueBall(
        JNIEnv* /*env*/, jobject /*thiz*/) {
    float baseX = PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.24f;
    float baseY = TABLE_H * 0.5f;
    for (int step = 0; step < 50; ++step) {
        float offsetY = ((step % 2 == 0) ? 1.0f : -1.0f) * float(step / 2) * (BALL_R * 2.1f);
        float cy = std::clamp(baseY + offsetY, PLAY_MIN_Y + BALL_R + 4.0f, PLAY_MAX_Y - BALL_R - 4.0f);
        if (!overlapsOtherBalls(0, baseX, cy)) {
            gState.balls[0] = {0, baseX, cy, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, true};
            return JNI_TRUE;
        }
    }
    gState.balls[0] = {0, baseX, baseY, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, true};
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativePlaceCueBall(
        JNIEnv* /*env*/, jobject /*thiz*/, jfloat x, jfloat y, jboolean behindHeadString) {
    float maxX = behindHeadString
            ? (PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.26f)
            : (PLAY_MAX_X - BALL_R - 4.0f);
    float cx = std::clamp(float(x), PLAY_MIN_X + BALL_R + 4.0f, maxX);
    float cy = std::clamp(float(y), PLAY_MIN_Y + BALL_R + 4.0f, PLAY_MAX_Y - BALL_R - 4.0f);

    if (isNearAnyPocket(cx, cy) || overlapsOtherBalls(0, cx, cy)) {
        return JNI_FALSE;
    }

    gState.balls[0].x = cx;
    gState.balls[0].y = cy;
    gState.balls[0].vx = 0.0f;
    gState.balls[0].vy = 0.0f;
    gState.balls[0].wx = 0.0f;
    gState.balls[0].wy = 0.0f;
    gState.balls[0].wz = 0.0f;
    gState.balls[0].active = true;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeShoot(
        JNIEnv* /*env*/, jobject /*thiz*/,
        jfloat angleRad, jfloat power01, jfloat spinX, jfloat spinY,
        jint forceLevel, jint spinLevel) {
    for (int i = 0; i < NUM_BALLS; ++i) {
        gState.balls[i].vx = 0.0f;
        gState.balls[i].vy = 0.0f;
        gState.balls[i].wx = 0.0f;
        gState.balls[i].wy = 0.0f;
        gState.balls[i].wz = 0.0f;
    }

    Ball& cue = gState.balls[0];
    if (!cue.active) return;

    int clampedForce = std::clamp(int(forceLevel), 1, 10);
    int clampedSpinLvl = std::clamp(int(spinLevel), 1, 10);

    // Curva de força calibrada estilo 8 Ball Pool (toques curtos suaves até estourada firme sem pinball infinito)
    float maxSpeed = 980.0f + float(clampedForce) * 58.0f;
    float spinCap = 0.62f + float(clampedSpinLvl) * 0.068f;

    float rawP = std::clamp(float(power01), 0.02f, 1.0f);
    float speed = std::max(24.0f, std::pow(rawP, 1.38f) * maxSpeed);

    float dirX = std::cos(angleRad);
    float dirY = std::sin(angleRad);
    cue.vx = dirX * speed;
    cue.vy = dirY * speed;

    float effSpinX = std::clamp(float(spinX), -1.0f, 1.0f) * spinCap;
    float effSpinY = std::clamp(float(spinY), -1.0f, 1.0f) * spinCap;

    // Giro inicial real da esfera rígida proporcional à força e ao ponto de batida na branca
    float rollFactor = (effSpinY >= 0.0f)
            ? (0.08f + 1.45f * effSpinY)
            : (0.08f + 1.60f * effSpinY);
    cue.wx = dirX * (speed * rollFactor);
    cue.wy = dirY * (speed * rollFactor);
    cue.wz = effSpinX * speed * 0.95f;

    gState.cuePreImpact = true;
    gState.firstHitBall = -1;
    gState.pottedMaskThisShot = 0;
    gState.railHitsThisShot = 0;
    gState.pottedPocketIndex.fill(-1);
}

/**
 * Retorno compactado em 30 bits para áudio físico preciso:
 * bit 0       : anyMoving
 * bits 1..8   : ballHitImpact (0..255)
 * bits 9..16  : railHitImpact (0..255)
 * bit 17      : ballPocketed
 * bits 18..29 : maxBallSpeedInt (0..4095)
 */
JNIEXPORT jint JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeStepPhysics(
        JNIEnv* /*env*/, jobject /*thiz*/, jfloat elapsedSeconds) {
    float clampedElapsed = std::clamp(float(elapsedSeconds), 0.001f, 0.05f);
    const int substeps = 8;
    float subDt = clampedElapsed / float(substeps);

    int peakBall = 0;
    int peakRail = 0;
    bool anyPocketed = false;

    for (int s = 0; s < substeps; ++s) {
        StepTelemetry t = stepSubframe(subDt);
        peakBall = std::max(peakBall, t.ballHitImpact);
        peakRail = std::max(peakRail, t.railHitImpact);
        if (t.pocketed) anyPocketed = true;
    }

    bool anyMoving = false;
    float maxSpeed = 0.0f;
    for (int i = 0; i < NUM_BALLS; ++i) {
        const Ball& b = gState.balls[i];
        if (!b.active) continue;
        if (b.vx != 0.0f || b.vy != 0.0f || b.wx != 0.0f || b.wy != 0.0f) {
            anyMoving = true;
            float sp = std::sqrt(b.vx * b.vx + b.vy * b.vy);
            if (sp > maxSpeed) maxSpeed = sp;
        }
    }

    int speedBits = std::clamp(int(maxSpeed), 0, 4095);
    int result = (anyMoving ? 1 : 0)
            | ((peakBall & 0xff) << 1)
            | ((peakRail & 0xff) << 9)
            | ((anyPocketed ? 1 : 0) << 17)
            | (speedBits << 18);
    return result;
}

JNIEXPORT void JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeGetBallsState(
        JNIEnv* env, jobject /*thiz*/, jfloatArray outBuffer) {
    jfloat temp[NUM_BALLS * 5];
    for (int i = 0; i < NUM_BALLS; ++i) {
        const Ball& b = gState.balls[i];
        temp[i * 5 + 0] = b.x;
        temp[i * 5 + 1] = b.y;
        temp[i * 5 + 2] = b.active ? b.vx : float(gState.pottedPocketIndex[i]);
        temp[i * 5 + 3] = b.vy;
        temp[i * 5 + 4] = b.active ? 1.0f : 0.0f;
    }
    env->SetFloatArrayRegion(outBuffer, 0, NUM_BALLS * 5, temp);
}

JNIEXPORT void JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeSetBallsState(
        JNIEnv* env, jobject /*thiz*/, jfloatArray inBuffer) {
    jfloat temp[NUM_BALLS * 5];
    env->GetFloatArrayRegion(inBuffer, 0, NUM_BALLS * 5, temp);
    for (int i = 0; i < NUM_BALLS; ++i) {
        gState.balls[i].number = i;
        gState.balls[i].x = temp[i * 5 + 0];
        gState.balls[i].y = temp[i * 5 + 1];
        gState.balls[i].vx = temp[i * 5 + 2];
        gState.balls[i].vy = temp[i * 5 + 3];
        gState.balls[i].wx = 0.0f;
        gState.balls[i].wy = 0.0f;
        gState.balls[i].wz = 0.0f;
        gState.balls[i].active = temp[i * 5 + 4] > 0.5f;
    }
}

JNIEXPORT jint JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeGetFirstHitBall(
        JNIEnv* /*env*/, jobject /*thiz*/) {
    return gState.firstHitBall;
}

JNIEXPORT jint JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeGetPottedMask(
        JNIEnv* /*env*/, jobject /*thiz*/) {
    return jint(gState.pottedMaskThisShot);
}

JNIEXPORT void JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeComputeAimGuide(
        JNIEnv* env, jobject /*thiz*/, jfloat angleRad, jfloat spinY, jint spinLevel, jfloatArray outGuide) {
    jfloat res[10] = {0};
    const Ball& cue = gState.balls[0];
    if (!cue.active) {
        env->SetFloatArrayRegion(outGuide, 0, 10, res);
        return;
    }

    float dx = std::cos(angleRad);
    float dy = std::sin(angleRad);
    float tMin = 2000.0f;
    int hitBallIdx = -1;

    for (int i = 1; i < NUM_BALLS; ++i) {
        const Ball& b = gState.balls[i];
        if (!b.active) continue;
        float ox = cue.x - b.x;
        float oy = cue.y - b.y;
        float proj = ox * dx + oy * dy;
        float c = ox * ox + oy * oy - (4.0f * BALL_R * BALL_R);
        float disc = proj * proj - c;
        if (disc < 0.0f) continue;
        float t = -proj - std::sqrt(disc);
        if (t > 0.01f && t < tMin) {
            tMin = t;
            hitBallIdx = i;
        }
    }

    float tWall = 2000.0f;
    if (dx > 1e-4f) tWall = std::min(tWall, (PLAY_MAX_X - BALL_R - cue.x) / dx);
    else if (dx < -1e-4f) tWall = std::min(tWall, (PLAY_MIN_X + BALL_R - cue.x) / dx);
    if (dy > 1e-4f) tWall = std::min(tWall, (PLAY_MAX_Y - BALL_R - cue.y) / dy);
    else if (dy < -1e-4f) tWall = std::min(tWall, (PLAY_MIN_Y + BALL_R - cue.y) / dy);

    if (tWall < tMin) {
        tMin = std::max(0.0f, tWall);
        hitBallIdx = -1;
    }

    float gx = cue.x + dx * tMin;
    float gy = cue.y + dy * tMin;

    res[0] = cue.x;
    res[1] = cue.y;
    res[2] = gx;
    res[3] = gy;
    res[4] = float(hitBallIdx);

    if (hitBallIdx > 0) {
        const Ball& target = gState.balls[hitBallIdx];
        float nx = target.x - gx;
        float ny = target.y - gy;
        float nl = std::sqrt(nx * nx + ny * ny);
        if (nl > 1e-4f) {
            nx /= nl;
            ny /= nl;
        }

        // Guia de percurso clara da bola-alvo (105 unidades proporcionais)
        float vn = std::max(0.0f, dx * nx + dy * ny);
        float tx = dx - vn * nx;
        float ty = dy - vn * ny;
        res[5] = target.x + nx * (105.0f * std::max(0.30f, vn));
        res[6] = target.y + ny * (105.0f * std::max(0.30f, vn));

        // Guia dinâmica da bola branca mostrando a deflexão real de Stun / Follow / Draw!
        int clampedSpinLvl = std::clamp(int(spinLevel), 1, 10);
        float spinCap = 0.62f + float(clampedSpinLvl) * 0.068f;
        float effSpinY = std::clamp(float(spinY), -1.0f, 1.0f) * spinCap;
        float effRoll = (effSpinY >= 0.0f)
                ? (0.12f + 1.35f * effSpinY)
                : (0.12f + 1.55f * effSpinY);

        float cueDirX = tx + dx * (effRoll * 0.48f);
        float cueDirY = ty + dy * (effRoll * 0.48f);
        float cueLen = std::sqrt(cueDirX * cueDirX + cueDirY * cueDirY);
        if (cueLen > 0.04f) {
            float previewDist = 42.0f + std::min(38.0f, cueLen * 30.0f);
            res[7] = gx + (cueDirX / cueLen) * previewDist;
            res[8] = gy + (cueDirY / cueLen) * previewDist;
        } else {
            res[7] = gx;
            res[8] = gy;
        }
        res[9] = 1.0f;
    }

    env->SetFloatArrayRegion(outGuide, 0, 10, res);
}

JNIEXPORT jstring JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeSignWallet(
        JNIEnv* env, jobject /*thiz*/, jstring payload) {
    const char* chars = env->GetStringUTFChars(payload, nullptr);
    std::string msg(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(payload, chars);

    std::string sig = computeWalletHmacHex(msg);
    return env->NewStringUTF(sig.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeVerifyWallet(
        JNIEnv* env, jobject /*thiz*/, jstring payload, jstring signature) {
    const char* pChars = env->GetStringUTFChars(payload, nullptr);
    const char* sChars = env->GetStringUTFChars(signature, nullptr);
    std::string msg(pChars ? pChars : "");
    std::string sig(sChars ? sChars : "");
    if (pChars) env->ReleaseStringUTFChars(payload, pChars);
    if (sChars) env->ReleaseStringUTFChars(signature, sChars);

    std::string expected = computeWalletHmacHex(msg);
    if (expected.size() != sig.size()) return JNI_FALSE;

    uint8_t diff = 0;
    for (size_t i = 0; i < expected.size(); ++i) {
        diff |= uint8_t(expected[i] ^ sig[i]);
    }
    return diff == 0 ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
