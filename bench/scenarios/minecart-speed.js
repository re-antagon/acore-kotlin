/**
 * Scenario: Minecart Speed & Damage
 * Target: org.antagon.acore.feature.items.MinecartSpeedListener & MinecraftDamageListener
 */
module.exports = {
  name: 'minecart-speed',
  description: 'Tests minecart movement on custom copper/gold blocks and high-speed collision damage',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:minecart-speed] Setting up copper track with minecarts...');
    await rcon.send('gamerule doMobSpawning false');
    // Build copper line with powered rails
    await rcon.send('fill -15 64 0 15 64 0 copper_block');
    await rcon.send('fill -15 65 0 15 65 0 powered_rail');
    await rcon.send('fill -15 63 0 15 63 0 redstone_block');
    
    // Spawn minecarts
    for (let x = -10; x <= 10; x += 5) {
      await rcon.send(`summon minecart ${x} 65 0`);
    }
    // Spawn some target mobs on track
    for (let x = -8; x <= 8; x += 4) {
      await rcon.send(`summon cow ${x} 65 0`);
    }

    await rcon.send('tp @a 0 66 0');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const cart = bot.nearestEntity(e => e.name === 'minecart');
          if (cart && bot.entity.position.distanceTo(cart.position) < 4) {
            bot.mount(cart);
            await new Promise(r => setTimeout(r, 3000));
            bot.dismount();
          }
          await new Promise(r => setTimeout(r, 1000));
        } catch (e) {
          await new Promise(r => setTimeout(r, 1000));
        }
      }
    };

    loop();

    return () => {
      running = false;
    };
  },

  async teardown(rcon) {
    console.log('[scenario:minecart-speed] Teardown...');
    try {
      await rcon.send('kill @e[type=minecart]');
      await rcon.send('kill @e[type=cow]');
      await rcon.send('fill -16 63 0 16 66 0 air');
    } catch (e) {}
  }
};
