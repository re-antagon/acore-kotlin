/**
 * Scenario: CoreProtect Visualizer
 * Target: org.antagon.acore.feature.coreprotect.CoreProtectVisualizerListener
 */
module.exports = {
  name: 'coreprotect-vis',
  description: 'Bots interact with blocks using CoreProtect inspection commands to stress phantom block packets',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:coreprotect-vis] Setting up coreprotect inspect blocks...');
    await rcon.send('fill -2 64 -2 2 64 2 stone');
    await rcon.send('tp @a 0 65 0');
    await rcon.send('op @a');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const stone = bot.findBlock({
            matching: (b) => b.name === 'stone',
            maxDistance: 4
          });
          if (stone) {
            bot.lookAt(stone.position.offset(0.5, 0.5, 0.5));
            bot.activateBlock(stone);
          }
          await new Promise(r => setTimeout(r, 400));
        } catch (e) {
          await new Promise(r => setTimeout(r, 500));
        }
      }
    };

    loop();

    return () => {
      running = false;
    };
  },

  async teardown(rcon) {
    console.log('[scenario:coreprotect-vis] Teardown...');
    try {
      await rcon.send('fill -2 64 -2 2 64 2 air');
    } catch (e) {}
  }
};
