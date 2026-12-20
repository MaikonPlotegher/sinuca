# Sinuca Arena Mobile (Android Nativo C++ NDK + Kotlin R8 + Servidor Autoritativo 1v1)

Jogo mobile de sinuca desenvolvido já com arquitetura segura desde a base:
- **Motor Nativo C++17 (`android/app/src/main/cpp/sinuca_core.cpp` -> `libsinuca_core.so`)**: física 2D em 240Hz, limites de força/efeito dos tacos e assinatura criptográfica **HMAC-SHA256** do cofre de moedas compilados para código de máquina (`arm64-v8a`, `armeabi-v7a`, `x86_64`) com símbolos ocultos (`-fvisibility=hidden -O3 -Wl,-s`).
- **App Android em Kotlin com Ofuscação R8/ProGuard (`android/`)**: Canvas landscape fullscreen em 60/120 FPS, controles táteis (mira na mesa, barra lateral para puxar o taco, seletor 2D de efeito e roda de ajuste fino).
- **Servidor Autoritativo Anti-Cheat 1v1 (`server/`)**: servidor WebSocket em Node.js/TypeScript onde o saldo da aposta (**50 moedas cada = pote de 100 moedas**), os limites do taco, o relógio do turno e a física da partida online rodam validados no servidor.

---

## Modos de Jogo e Sistemas

1. **Menu Principal**:
   - **JOGAR 1v1 (Aposta: 50 Moedas • Prêmio: 100 Moedas)**:
     - *1v1 Online (Servidor Anti-Cheat)*: conecta dois jogadores em tempo real via WebSocket.
     - *1v1 Rápido vs Bot Mestre*: partida imediata valendo 50 moedas contra a IA embutida.
   - **TREINAR (2 Mesas)**:
     - *Mesa 1 — Contra o Tempo*: encaçape o máximo de bolas antes do tempo acabar (`+5s` por bola encaçapada, `+15s` ao limpar a mesa e rearmar, `-5s` se derrubar a branca).
     - *Mesa 2 — Passa e Joga (2 Pessoas)*: partida completa de Bola 8 (Lisas 1–7 vs Listradas 9–15 + Bola 8) para 2 pessoas no mesmo celular.
   - **TACOS (Loja & Evolução)**:
     - 5 tacos (*Aprendiz*, *Esmeralda*, *Trovão*, *Imperial* e *Fênix*) com níveis evoluíveis de **Força**, **Efeito** e **Tempo** (1 a 10).

---

## Como Gerar o `.APK` Assinado e Ofuscado (GitHub Actions)

O projeto já inclui o workflow [`.github/workflows/build-android-apk.yml`](.github/workflows/build-android-apk.yml):
1. Suba esta pasta para um repositório no seu GitHub (branch `main` ou `master`).
2. Na aba **Actions** do GitHub, o job **Build Sinuca Arena APK (NDK C++ & R8 Release)** compilará automaticamente o C++ NDK + Kotlin ofuscado com R8 e assinará o APK.
3. Baixe o artefato **`sinuca-arena-release-apk`** (`app-release.apk`) e instale direto no celular Android.

*(Dica: Em produção, você pode cadastrar `KEYSTORE_PASSWORD`, `KEY_ALIAS` e `KEY_PASSWORD` nos Secrets do repositório no GitHub para usar sua chave privada definitiva.)*

---

## Como Rodar o Servidor Autoritativo 1v1

No Windows, dê dois cliques em `iniciar-servidor-1v1.bat` ou rode no terminal:
```powershell
node server/src/server.ts
```
O terminal exibirá o endereço `ws://SEU_IP_WIFI:3456/ws` para colocar na opção **Jogar 1v1 -> 1v1 Online** nos celulares conectados ao Wi-Fi.
