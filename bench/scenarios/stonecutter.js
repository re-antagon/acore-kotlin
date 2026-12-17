/**
 * Scenario: Stonecutter Block Processor
 * Target: org.antagon.acore.feature.blocks.StonecutterBlockProcessorListener
 */
module.exports = {
  name: 'stonecutter',
  description: 'Bots interact with stonecutter block to stress custom processing recipes',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:stonecutter] Placing stonecutters...');
    await rcon.send('setblock 0 64 2 stonecutter');
    await rcon.send('give @a stone 64');
    await rcon.send('tp @a 0 65 0');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const cutter = bot.findBlock({
            matching: (b) => b.name === 'stonecutter',
            maxDistance: 4
          });
          if (cutter) {
            bot.lookAt(cutter.position.offset(0.5, 0.5, 0.5));
            bot.activateBlock(cutter);
            await new Promise(r => setTimeout(r, 400));
            bot.closeWindow(bot.currentWindow);
          }
          await new Promise(r => setTimeout(r, 300));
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
    console.log('[scenario:stonecutter] Teardown...');
    try {
      await rcon.send('setblock 0 64 2 air');
    } catch (e) {}
  }
};
