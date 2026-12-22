/**
 * Scenario: Block Interactions (Place / Break / Click)
 * Target: org.antagon.acore.feature.player.BlockInteractionListener & BlockInteractionTracker
 */
module.exports = {
  name: 'block-interaction',
  description: 'Bots spam block placements and breaks to stress BlockInteractionTracker hash map and cleanup',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:block-interaction] Setting up block interaction area...');
    await rcon.send('fill -5 63 -5 5 63 5 bedrock');
    await rcon.send('fill -5 64 -5 5 66 5 air');
    await rcon.send('give @a dirt 64');
    await rcon.send('give @a diamond_shovel{Enchantments:[{id:"minecraft:efficiency",lvl:5s}]}');
    await rcon.send('tp @a 0 64 0');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const dirtBlock = bot.findBlock({
            matching: (b) => b.name === 'dirt',
            maxDistance: 4
          });

          if (dirtBlock) {
            // Break it
            await bot.dig(dirtBlock);
          } else {
            // Place dirt on ground
            const ground = bot.findBlock({
              matching: (b) => b.name === 'bedrock',
              maxDistance: 4
            });
            if (ground) {
              const dirtItem = bot.inventory.items().find(i => i.name === 'dirt');
              if (dirtItem) {
                await bot.equip(dirtItem, 'hand');
                await bot.placeBlock(ground, { x: 0, y: 1, z: 0 });
              }
            }
          }
          await new Promise(r => setTimeout(r, 100));
        } catch (e) {
          await new Promise(r => setTimeout(r, 200));
        }
      }
    };

    loop();

    return () => {
      running = false;
    };
  },

  async teardown(rcon) {
    console.log('[scenario:block-interaction] Teardown...');
    try {
      await rcon.send('fill -5 64 -5 5 68 5 air');
    } catch (e) {}
  }
};
