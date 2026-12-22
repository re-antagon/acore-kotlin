/**
 * Scenario: Soul Soil Tilling
 * Target: org.antagon.acore.feature.blocks.SoulSoilTillListener
 */
module.exports = {
  name: 'soul-soil',
  description: 'Bots till soul soil blocks with hoes to test custom conversion logic',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:soul-soil] Setting up soul soil patch...');
    await rcon.send('fill -3 64 -3 3 64 3 soul_soil');
    await rcon.send('give @a netherite_hoe');
    await rcon.send('tp @a 0 65 0');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const soil = bot.findBlock({
            matching: (b) => b.name === 'soul_soil',
            maxDistance: 4
          });
          if (soil) {
            bot.lookAt(soil.position.offset(0.5, 1, 0.5));
            bot.activateBlock(soil);
          }
          await new Promise(r => setTimeout(r, 200));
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
    console.log('[scenario:soul-soil] Teardown...');
    try {
      await rcon.send('fill -3 64 -3 3 64 3 air');
    } catch (e) {}
  }
};
