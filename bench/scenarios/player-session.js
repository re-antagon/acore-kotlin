/**
 * Scenario: Player Sessions & Join/Quit Traffic
 * Target: org.antagon.acore.feature.player.SessionDataListener & XaeroFairPlayListener
 */
module.exports = {
  name: 'player-session',
  description: 'Simulates rapid joins, channel handshakes (Xaero Minimap), and quits',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:player-session] Setting up session test...');
    await rcon.send('gamerule doMobSpawning false');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          // Send custom plugin channel if needed or jump/move
          bot.setControlState('jump', true);
          await new Promise(r => setTimeout(r, 200));
          bot.setControlState('jump', false);
          await new Promise(r => setTimeout(r, 500));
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
