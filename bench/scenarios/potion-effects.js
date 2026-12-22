/**
 * Scenario: Fog & Indicator Potion Effects
 * Target: org.antagon.acore.feature.player.FogPotionListener & IndicatorPotionListener
 */
module.exports = {
  name: 'potion-effects',
  description: 'Bots throw splash potions to trigger fog cloud and damage indicator particle events',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:potion-effects] Giving splash potions...');
    await rcon.send('gamerule doMobSpawning false');
    await rcon.send('give @a splash_potion{Potion:"minecraft:harming"} 64');
    await rcon.send('tp @a 0 65 0');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const potion = bot.inventory.items().find(i => i.name.includes('potion'));
          if (potion) {
            await bot.equip(potion, 'hand');
            bot.lookAt(bot.entity.position.offset(0, -1, 0));
            bot.activateItem();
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
    console.log('[scenario:potion-effects] Teardown...');
    try {
      await rcon.send('clear @a');
    } catch (e) {}
  }
};
