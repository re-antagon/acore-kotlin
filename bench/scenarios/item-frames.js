/**
 * Scenario: Item Frame Invisibility Toggle
 * Target: org.antagon.acore.feature.items.ItemFrameListener
 */
module.exports = {
  name: 'item-frames',
  description: 'Spam clicks item frames with shears to toggle invisibility',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:item-frames] Setting up item frames wall...');
    await rcon.send('gamerule doMobSpawning false');
    await rcon.send('kill @e[type=item_frame]');
    await rcon.send('tp @a 0 65 0');
    
    // Build a stone wall and place item frames
    await rcon.send('fill -3 64 2 3 67 2 stone');
    for (let x = -2; x <= 2; x++) {
      for (let y = 64; y <= 66; y++) {
        await rcon.send(`setblock ${x} ${y} 2 stone`);
        await rcon.send(`summon item_frame ${x} ${y} 1 {Facing:2,Item:{id:"minecraft:diamond",Count:1b}}`);
      }
    }

    // Give shears to all players
    await rcon.send('give @a shears');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const frame = bot.nearestEntity(e => e.name === 'item_frame');
          if (frame && bot.entity.position.distanceTo(frame.position) < 4.5) {
            bot.lookAt(frame.position.offset(0, 0.5, 0));
            bot.activateEntity(frame);
          }
          await new Promise(r => setTimeout(r, 100)); // 10 clicks/sec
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
    console.log('[scenario:item-frames] Cleaning up item frames...');
    try {
      await rcon.send('kill @e[type=item_frame]');
      await rcon.send('fill -3 64 2 3 67 2 air');
    } catch (e) {}
  }
};
