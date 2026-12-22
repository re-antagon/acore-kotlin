/**
 * Scenario: Block Burning & Charcoal Drops
 * Target: org.antagon.acore.feature.blocks.BlockBurnListener
 */
module.exports = {
  name: 'block-burn',
  description: 'Spawns wooden structures and sets them on fire to test bushfire limiter and charcoal drop logic',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:block-burn] Setting up wooden structures...');
    await rcon.send('gamerule doFireTick true');
    await rcon.send('fill -5 64 -5 5 66 5 oak_planks');
    await rcon.send('fill -4 65 -4 4 66 4 oak_log');
    await rcon.send('give @a flint_and_steel');
    await rcon.send('tp @a 0 67 0');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          // Find plank or log block nearby and ignite it
          const block = bot.findBlock({
            matching: (b) => b.name.includes('planks') || b.name.includes('log'),
            maxDistance: 4
          });
          if (block) {
            bot.lookAt(block.position.offset(0.5, 1, 0.5));
            bot.activateBlock(block);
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
    console.log('[scenario:block-burn] Teardown...');
    try {
      await rcon.send('fill -6 63 -6 6 68 6 air');
      await rcon.send('gamerule doFireTick false');
    } catch (e) {}
  }
};
