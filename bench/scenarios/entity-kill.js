/**
 * Scenario: Entity Kill & Tracking
 * Target: org.antagon.acore.feature.entity.EntityKillListener & EntityKillTracker
 */
module.exports = {
  name: 'entity-kill',
  description: 'Bots attack and kill spawned mobs to stress EntityKillTracker and drop logic',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:entity-kill] Spawning target mobs...');
    await rcon.send('gamerule doMobSpawning false');
    await rcon.send('kill @e[type=!player]');
    await rcon.send('fill -4 64 -4 4 64 4 bedrock');
    await rcon.send('tp @a 0 65 0');
    await rcon.send('give @a netherite_sword{Enchantments:[{id:"minecraft:sharpness",lvl:5s}]}');

    for (let i = 0; i < 20; i++) {
      const rx = (i % 5) - 2;
      const rz = Math.floor(i / 5) - 2;
      await rcon.send(`summon zombie ${rx} 65 ${rz} {NoAI:1b}`);
    }
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const mob = bot.nearestEntity(e => e.name === 'zombie');
          if (mob && bot.entity.position.distanceTo(mob.position) < 3.5) {
            bot.lookAt(mob.position.offset(0, 1.2, 0));
            bot.attack(mob);
          }
          await new Promise(r => setTimeout(r, 150));
        } catch (e) {
          await new Promise(r => setTimeout(r, 300));
        }
      }
    };

    loop();

    return () => {
      running = false;
    };
  },

  async teardown(rcon) {
    console.log('[scenario:entity-kill] Teardown...');
    try {
      await rcon.send('kill @e[type=zombie]');
      await rcon.send('kill @e[type=item]');
    } catch (e) {}
  }
};
