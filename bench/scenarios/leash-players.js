/**
 * Scenario: Leash Players & Mobs
 * Target: org.antagon.acore.feature.leash.LeashPlayersModule
 */
module.exports = {
  name: 'leash-players',
  description: 'Bots repeatedly leash each other and nearby mobs with lead items',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:leash-players] Setting up leash scenario...');
    await rcon.send('gamerule doMobSpawning false');
    await rcon.send('tp @a 0 65 0');
    await rcon.send('give @a lead 64');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          const target = bot.nearestEntity(e => e.type === 'player' && e.id !== bot.entity.id);
          if (target && bot.entity.position.distanceTo(target.position) < 4) {
            bot.lookAt(target.position.offset(0, 1, 0));
            bot.activateEntity(target);
          }
          await new Promise(r => setTimeout(r, 250));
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
    console.log('[scenario:leash-players] Teardown...');
    try {
      await rcon.send('clear @a lead');
    } catch (e) {}
  }
};
