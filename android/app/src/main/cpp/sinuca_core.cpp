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
constexpr float ROLL_FRICTION = 215.0f;
constexpr float SLIDE_DRAG = 0.85f;
constexpr float E_BALL = 0.955f;
constexpr float E_WALL = 0.80f;
constexpr int NUM_BALLS = 16;

struct Pocket {
    float x;
    float y;
    float captureRadius;
    float mouthRadius;
};

// 6 caçapas alinhadas aos cantos chanfrados e meios das tabelas
constexpr std::array<Pocket, 6> POCKETS = {{
    {PLAY_MIN_X - 5.0f, PLAY_MIN_Y - 5.0f, 22.5f, 34.0f},
    {TABLE_W * 0.5f,    PLAY_MIN_Y - 8.0f, 20.5f, 30.0f},
    {PLAY_MAX_X + 5.0f, PLAY_MIN_Y - 5.0f, 22.5f, 34.0f},
    {PLAY_MIN_X - 5.0f, PLAY_MAX_Y + 5.0f, 22.5f, 34.0f},
    {TABLE_W * 0.5f,    PLAY_MAX_Y + 8.0f, 20.5f, 30.0f},
    {PLAY_MAX_X + 5.0f, PLAY_MAX_Y + 5.0f, 22.5f, 34.0f}
}};

struct Ball {
    int number;
    float x;
    float y;
    float vx;
    float vy;
    bool active;
    int lastPocketIdx;
};

struct EngineState {
    std::array<Ball, NUM_BALLS> balls;
    float cueSpinX = 0.0f;
    float cueSpinY = 0.0f;
    bool spinPending = false;
    int firstHitBall = -1;
    uint32_t pottedMaskThisShot = 0;
    int railHitsThisShot = 0;
    std::array<int, NUM_BALLS> pottedPocketIndex;
};

EngineState gState;

bool isInsidePocketMouth(float x, float y) {
    for (const auto& p : POCKETS) {
        float dx = x - p.x;
        float dy = y - p.y;
        if (dx * dx + dy * dy < p.mouthRadius * p.mouthRadius) {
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
        gState.balls[0] = {0, PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.24f, TABLE_H * 0.5f, 0.0f, 0.0f, true, -1};
    }

    // Triângulo oficial alternando Grupo 1 (Vermelhas 1..7) e Grupo 2 (Amarelas 9..15) com a 8 Preta no centro
    const int rackOrder[15] = {
        1,
        9, 2,
        10, 8, 3,
        4, 11, 5, 12,
        13, 6, 14, 7, 15
    };

    const float apexX = PLAY_MIN_X + (PLAY_MAX_X - PLAY_MIN_X) * 0.71f;
    const float apexY = TABLE_H * 0.5f;
    const float rowStepX = BALL_R * 1.75f;
    const float colStepY = BALL_R * 2.03f;

    int idx = 0;
    for (int row = 0; row < 5; ++row) {
        for (int col = 0; col <= row; ++col) {
            int ballNum = rackOrder[idx++];
            float bx = apexX + row * rowStepX;
            float by = apexY + (col - row * 0.5f) * colStepY;
            gState.balls[ballNum] = {ballNum, bx, by, 0.0f, 0.0f, true, -1};
        }
    }

    gState.firstHitBall = -1;
    gState.pottedMaskThisShot = 0;
    gState.railHitsThisShot = 0;
    gState.spinPending = false;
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

int stepSubframe(float dt) {
    int maxImpact = 0;

    for (int i = 0; i < NUM_BALLS; ++i) {
        Ball& b = gState.balls[i];
        if (!b.active) continue;
        if (b.vx == 0.0f && b.vy == 0.0f) continue;

        b.x += b.vx * dt;
        b.y += b.vy * dt;

        // Atrito realista de duas fases: arrasto proporcional em alta velocidade + rolamento suave até parar
        float speed = std::sqrt(b.vx * b.vx + b.vy * b.vy);
        float decel = ROLL_FRICTION + speed * SLIDE_DRAG;
        float newSpeed = std::max(0.0f, speed - decel * dt);
        if (newSpeed < 2.2f) {
            b.vx = 0.0f;
            b.vy = 0.0f;
        } else {
            float ratio = newSpeed / speed;
            b.vx *= ratio;
            b.vy *= ratio;
        }

        // Checar aproximação e queda natural nas 6 caçapas (funil gravitacional na borda do buraco)
        for (int pIdx = 0; pIdx < 6; ++pIdx) {
            const auto& p = POCKETS[pIdx];
            float dx = p.x - b.x;
            float dy = p.y - b.y;
            float distSq = dx * dx + dy * dy;

            if (distSq < p.captureRadius * p.captureRadius) {
                b.active = false;
                b.vx = 0.0f;
                b.vy = 0.0f;
                b.x = p.x;
                b.y = p.y;
                b.lastPocketIdx = pIdx;
                gState.pottedPocketIndex[i] = pIdx;
                gState.pottedMaskThisShot |= (1u << i);
                maxImpact = std::max(maxImpact, 210);
                break;
            } else if (distSq < p.mouthRadius * p.mouthRadius) {
                // Puxa suavemente a bola quando ela já entrou na boca chanfrada da caçapa
                float dist = std::sqrt(distSq);
                if (dist > 0.5f) {
                    float pull = 680.0f * (1.0f - dist / p.mouthRadius);
                    b.vx += (dx / dist) * pull * dt;
                    b.vy += (dy / dist) * pull * dt;
                }
            }
        }
        if (!b.active) continue;

        // Colisão com tabelas (respeitando a abertura das bocas das caçapas)
        bool inMouth = isInsidePocketMouth(b.x, b.y);
        bool hitWall = false;

        if (!inMouth) {
            if (b.x < PLAY_MIN_X + BALL_R) {
                b.x = PLAY_MIN_X + BALL_R;
                b.vx = std::abs(b.vx) * E_WALL;
                b.vy = b.vy * E_WALL + (i == 0 ? gState.cueSpinX * 135.0f : 0.0f);
                hitWall = true;
            } else if (b.x > PLAY_MAX_X - BALL_R) {
                b.x = PLAY_MAX_X - BALL_R;
                b.vx = -std::abs(b.vx) * E_WALL;
                b.vy = b.vy * E_WALL - (i == 0 ? gState.cueSpinX * 135.0f : 0.0f);
                hitWall = true;
            }

            if (b.y < PLAY_MIN_Y + BALL_R) {
                b.y = PLAY_MIN_Y + BALL_R;
                b.vy = std::abs(b.vy) * E_WALL;
                b.vx = b.vx * E_WALL - (i == 0 ? gState.cueSpinX * 135.0f : 0.0f);
                hitWall = true;
            } else if (b.y > PLAY_MAX_Y - BALL_R) {
                b.y = PLAY_MAX_Y - BALL_R;
                b.vy = -std::abs(b.vy) * E_WALL;
                b.vx = b.vx * E_WALL + (i == 0 ? gState.cueSpinX * 135.0f : 0.0f);
                hitWall = true;
            }
        } else {
            // Limite externo de segurança dentro do fundo da caçapa para nunca escapar da mesa
            b.x = std::clamp(b.x, PLAY_MIN_X - 18.0f, PLAY_MAX_X + 18.0f);
            b.y = std::clamp(b.y, PLAY_MIN_Y - 18.0f, PLAY_MAX_Y + 18.0f);
        }

        if (hitWall) {
            if (i == 0) gState.cueSpinX *= 0.45f;
            gState.railHitsThisShot++;
            maxImpact = std::max(maxImpact, std::min(150, int(speed * 0.11f)));
        }
    }

    // Colisão bola com bola
    for (int i = 0; i < NUM_BALLS; ++i) {
        Ball& a = gState.balls[i];
        if (!a.active) continue;
        for (int j = i + 1; j < NUM_BALLS; ++j) {
            Ball& b = gState.balls[j];
            if (!b.active) continue;

            float dx = b.x - a.x;
            float dy = b.y - a.y;
            float distSq = dx * dx + dy * dy;
            float minDist = BALL_R * 2.0f;
            if (distSq >= minDist * minDist || distSq < 1e-6f) continue;

            float dist = std::sqrt(distSq);
            float nx = dx / dist;
            float ny = dy / dist;
            float overlap = (minDist - dist) * 0.5f;

            a.x -= nx * overlap;
            a.y -= ny * overlap;
            b.x += nx * overlap;
            b.y += ny * overlap;

            float vrel = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny;
            if (vrel <= 0.0f) continue;

            float impulse = vrel * (1.0f + E_BALL) * 0.5f;
            a.vx -= impulse * nx;
            a.vy -= impulse * ny;
            b.vx += impulse * nx;
            b.vy += impulse * ny;

            if (gState.firstHitBall == -1 && (i == 0 || j == 0)) {
                gState.firstHitBall = (i == 0) ? j : i;
            }

            if (i == 0 && gState.spinPending) {
                a.vx += nx * gState.cueSpinY * vrel * 0.55f;
                a.vy += ny * gState.cueSpinY * vrel * 0.55f;
                gState.spinPending = false;
            } else if (j == 0 && gState.spinPending) {
                b.vx -= nx * gState.cueSpinY * vrel * 0.55f;
                b.vy -= ny * gState.cueSpinY * vrel * 0.55f;
                gState.spinPending = false;
            }

            maxImpact = std::max(maxImpact, std::min(190, int(vrel * 0.15f)));
        }
    }

    return maxImpact;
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
            gState.balls[0] = {0, baseX, cy, 0.0f, 0.0f, true, -1};
            return JNI_TRUE;
        }
    }
    gState.balls[0] = {0, baseX, baseY, 0.0f, 0.0f, true, -1};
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

    if (isInsidePocketMouth(cx, cy) || overlapsOtherBalls(0, cx, cy)) {
        return JNI_FALSE;
    }

    gState.balls[0].x = cx;
    gState.balls[0].y = cy;
    gState.balls[0].vx = 0.0f;
    gState.balls[0].vy = 0.0f;
    gState.balls[0].active = true;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeShoot(
        JNIEnv* /*env*/, jobject /*thiz*/,
        jfloat angleRad, jfloat power01, jfloat spinX, jfloat spinY,
        jint forceLevel, jint spinLevel) {
    Ball& cue = gState.balls[0];
    if (!cue.active) return;

    int clampedForce = std::clamp(int(forceLevel), 1, 10);
    int clampedSpinLvl = std::clamp(int(spinLevel), 1, 10);

    // Curva progressiva exponencial (1.55) para controle fino em tacadas leves e explosão em 100%
    float maxSpeed = 1050.0f + float(clampedForce) * 115.0f;
    float maxSpinCap = 0.25f + float(clampedSpinLvl) * 0.075f;

    float rawP = std::clamp(float(power01), 0.03f, 1.0f);
    float curvedP = std::pow(rawP, 1.55f);
    float speed = std::max(75.0f, curvedP * maxSpeed);

    cue.vx = std::cos(angleRad) * speed;
    cue.vy = std::sin(angleRad) * speed;

    gState.cueSpinX = std::clamp(float(spinX), -1.0f, 1.0f) * maxSpinCap;
    gState.cueSpinY = std::clamp(float(spinY), -1.0f, 1.0f) * maxSpinCap;
    gState.spinPending = true;
    gState.firstHitBall = -1;
    gState.pottedMaskThisShot = 0;
    gState.railHitsThisShot = 0;
    gState.pottedPocketIndex.fill(-1);
}

JNIEXPORT jint JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeStepPhysics(
        JNIEnv* /*env*/, jobject /*thiz*/, jfloat elapsedSeconds) {
    float clampedElapsed = std::clamp(float(elapsedSeconds), 0.001f, 0.05f);
    const int substeps = 5;
    float subDt = clampedElapsed / float(substeps);
    int peakImpact = 0;

    for (int s = 0; s < substeps; ++s) {
        peakImpact = std::max(peakImpact, stepSubframe(subDt));
    }

    bool anyMoving = false;
    for (int i = 0; i < NUM_BALLS; ++i) {
        if (gState.balls[i].active && (gState.balls[i].vx != 0.0f || gState.balls[i].vy != 0.0f)) {
            anyMoving = true;
            break;
        }
    }

    return (anyMoving ? 1 : 0) | ((peakImpact & 0xff) << 8);
}

JNIEXPORT void JNICALL
Java_com_sinucaarena_mobile_engine_NativeBridge_nativeGetBallsState(
        JNIEnv* env, jobject /*thiz*/, jfloatArray outBuffer) {
    jfloat temp[NUM_BALLS * 5];
    for (int i = 0; i < NUM_BALLS; ++i) {
        const Ball& b = gState.balls[i];
        temp[i * 5 + 0] = b.x;
        temp[i * 5 + 1] = b.y;
        // Quando inativa, passamos em vx o índice da caçapa onde caiu para animar a queda suave!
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
        JNIEnv* env, jobject /*thiz*/, jfloat angleRad, jfloatArray outGuide) {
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
        float vn = dx * nx + dy * ny;
        float tx = dx - vn * nx;
        float ty = dy - vn * ny;
        res[5] = target.x + nx * (62.0f * std::max(0.25f, vn));
        res[6] = target.y + ny * (62.0f * std::max(0.25f, vn));
        res[7] = gx + tx * 45.0f;
        res[8] = gy + ty * 45.0f;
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
