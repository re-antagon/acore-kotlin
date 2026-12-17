/**
 * Scenario: Banner On Head
 * Target: org.antagon.acore.feature.items.BannerHeadListener
 */
module.exports = {
  name: 'banner-head',
  description: 'Bots repeatedly equip and unequip banners into helmet slot to test inventory click events',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:banner-head] Preparing banners...');
    await rcon.send('give @a red_banner 16');
    await rcon.send('tp @a 0 65 0');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const banner = bot.inventory.items().find(i => i.name.includes('banner'));
          if (banner) {
            // Equip to head slot (slot 5)
            await bot.equip(banner, 'head');
            await new Promise(r => setTimeout(r, 200));
            await bot.unequip('head');
            await new Promise(r => setTimeout(r, 200));
          }
        } catch (e) {
          await new Promise(r => setTimeout(r, 400));
        }
      }
    };

    loop();

    return () => {
      running = false;
    };
  },

  async teardown(rcon) {
    console.log('[scenario:banner-head] Teardown...');
    try {
      await rcon.send('clear @a');
    } catch (e) {}
  }
};
