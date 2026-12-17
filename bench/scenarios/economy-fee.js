/**
 * Scenario: Coin Transfer Fee
 * Target: org.antagon.acore.feature.economy.CoinTransferFeeListener
 */
module.exports = {
  name: 'economy-fee',
  description: 'Bots execute coin transfers to test fee calculation and transaction hooks',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:economy-fee] Setting up economy fee test...');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const target = `bench_bot_${(index % 4) + 1}`;
          bot.chat(`/pay ${target} 10`);
          await new Promise(r => setTimeout(r, 800));
        } catch (e) {
          await new Promise(r => setTimeout(r, 1000));
        }
      }
    };

    loop();

    return () => {
      running = false;
    };
  },

  async teardown(rcon) {}
};
