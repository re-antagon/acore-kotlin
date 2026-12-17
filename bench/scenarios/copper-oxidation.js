/**
 * Scenario: Copper Oxidation & Waxing
 * Target: org.antagon.acore.feature.blocks.CopperOxidationListener
 */
module.exports = {
  name: 'copper-oxidation',
  description: 'Bots scrape and wax copper blocks using stone axes and honeycomb',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:copper-oxidation] Setting up copper blocks platform...');
    await rcon.send('fill -3 64 -3 3 64 3 oxidized_copper');
    await rcon.send('give @a diamond_axe');
    await rcon.send('give @a honeycomb 64');
    await rcon.send('tp @a 0 65 0');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const copper = bot.findBlock({
            matching: (b) => b.name.includes('copper'),
            maxDistance: 4
          });
          if (copper) {
            bot.lookAt(copper.position.offset(0.5, 0.5, 0.5));
            bot.activateBlock(copper);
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
    console.log('[scenario:copper-oxidation] Teardown...');
    try {
      await rcon.send('fill -3 64 -3 3 64 3 air');
    } catch (e) {}
  }
};
