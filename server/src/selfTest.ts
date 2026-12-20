import * as assert from 'node:assert/strict';
import { createArenaServer } from './server.ts';

async function runTest(): Promise<void> {
  console.log('[1/4] Testando inicialização do Servidor Autoritativo 1v1...');
  const server = createArenaServer();
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', () => resolve()));
  const addr = server.address();
  if (!addr || typeof addr === 'string') throw new Error('Porta inválida');
  const port = addr.port;

  const healthRes = await fetch(`http://127.0.0.1:${port}/api/health`);
  const health = (await healthRes.json()) as { status: string };
  assert.equal(health.status, 'ok');

  console.log('[2/4] Simulando 2 jogadores mobile conectando na Mesa 1v1 (aposta 50 moedas cada)...');
  const ws1 = new WebSocket(`ws://127.0.0.1:${port}/ws`);
  const ws2 = new WebSocket(`ws://127.0.0.1:${port}/ws`);

  const p1Events: Array<Record<string, unknown>> = [];
  const p2Events: Array<Record<string, unknown>> = [];

  const waitEvent = (
    bucket: Array<Record<string, unknown>>,
    expectedType: string
  ): Promise<Record<string, unknown>> =>
    new Promise((resolve, reject) => {
      const deadline = setTimeout(() => reject(new Error(`Timeout aguardando ${expectedType}`)), 6000);
      const timer = setInterval(() => {
        const found = bucket.find((e) => e.type === expectedType);
        if (found) {
          clearInterval(timer);
          clearTimeout(deadline);
          resolve(found);
        }
      }, 25);
    });

  ws1.addEventListener('message', (ev) => p1Events.push(JSON.parse(String(ev.data))));
  ws2.addEventListener('message', (ev) => p2Events.push(JSON.parse(String(ev.data))));

  await Promise.all([
    new Promise<void>((r) => ws1.addEventListener('open', () => r())),
    new Promise<void>((r) => ws2.addEventListener('open', () => r()))
  ]);

  const idA = `testA_${Date.now()}`;
  const idB = `testB_${Date.now()}`;

  ws1.send(
    JSON.stringify({
      type: 'join_1v1',
      playerId: idA,
      playerName: 'Maiko',
      coins: 200,
      cueId: 'thunder',
      forceLevel: 6,
      spinLevel: 5,
      tempoLevel: 5
    })
  );
  await waitEvent(p1Events, 'waiting');

  ws2.send(
    JSON.stringify({
      type: 'join_1v1',
      playerId: idB,
      playerName: 'Desafiante',
      coins: 200,
      cueId: 'classic',
      forceLevel: 3,
      spinLevel: 2,
      tempoLevel: 3
    })
  );

  const start1 = await waitEvent(p1Events, 'match_start');
  const start2 = await waitEvent(p2Events, 'match_start');
  assert.equal(start1.yourCoins, 150, 'Servidor deveria descontar 50 moedas do Jogador 1 (200 -> 150)');
  assert.equal(start2.yourCoins, 150, 'Servidor deveria descontar 50 moedas do Jogador 2 (200 -> 150)');

  console.log('[3/4] Testando validação autoritativa da tacada inicial e sincronização...');
  ws1.send(
    JSON.stringify({
      type: 'shoot',
      angle: 0.01,
      power: 0.95,
      spinX: 0,
      spinY: 0.3
    })
  );

  await waitEvent(p2Events, 'shot_broadcast');
  const turnSync = await waitEvent(p1Events, 'turn_state');
  assert.ok(Array.isArray(turnSync.balls) && (turnSync.balls as number[]).length === 80);

  console.log('[4/4] Testando entrega do pote de 100 moedas ao vencedor (W.O. ao desconectar)...');
  ws2.close();
  const matchOver = await waitEvent(p1Events, 'match_over');
  assert.equal(matchOver.winnerSlot, 0);
  assert.equal(matchOver.yourCoins, 250, 'Vencedor deveria receber o pote de 100 moedas (150 + 100 = 250)');

  ws1.close();
  server.close();
  console.log('SUCESSO: Servidor Autoritativo 1v1, apostas de 50 moedas e física validados!');
}

runTest().catch((err) => {
  console.error('FALHA NO TESTE:', err);
  process.exit(1);
});
