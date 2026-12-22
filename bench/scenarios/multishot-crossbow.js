/**
 * Scenario: Multishot Crossbow
 * Target: org.antagon.acore.feature.items.MultishotCrossbowListener
 */
module.exports = {
  name: 'multishot-crossbow',
  description: 'Bots spam loaded multishot crossbows to stress projectile listener logic',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:multishot-crossbow] Preparing crossbows and arrows...');
    await rcon.send('gamerule doMobSpawning false');
    await rcon.send('tp @a 0 65 0');
    await rcon.send('give @a crossbow{Enchantments:[{id:"minecraft:multishot",lvl:1s},{id:"minecraft:quick_charge",lvl:3s}]} 1');
    await rcon.send('give @a arrow 64');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          // Charge and release crossbow
          bot.activateItem();
          await new Promise(r => setTimeout(r, 600));
          bot.deactivateItem();
          await new Promise(r => setTimeout(r, 100));
          bot.activateItem(); // fire
          await new Promise(r => setTimeout(r, 100));
          bot.deactivateItem();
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
    console.log('[scenario:multishot-crossbow] Teardown...');
    try {
      await rcon.send('kill @e[type=arrow]');
      await rcon.send('clear @a');
    } catch (e) {}
  }
};
