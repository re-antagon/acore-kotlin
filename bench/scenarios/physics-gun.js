/**
 * Scenario: Physics Gun & Grab System
 * Target: org.antagon.acore.feature.physicsgun.PhysicsGunModule & GrabManager
 */
module.exports = {
  name: 'physics-gun',
  description: 'Tests raycasting, entity holding, GrabTickTask tick loop, and distance adjustments',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:physics-gun] Setting up physics gun scenario...');
    await rcon.send('gamerule doMobSpawning false');
    await rcon.send('tp @a 0 65 0');
    
    // Give all players blaze rods (default physics gun item usually blaze rod or stick)
    await rcon.send('give @a blaze_rod{CustomModelData:1,display:{Name:\'{"text":"Physics Gun"}\'}}');
    await rcon.send('give @a stick{display:{Name:\'{"text":"Physics Gun"}\'}}');

    // Give OP to bots so they have permission acore.physicsgun.use
    await rcon.send('op @a');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          // If index is even, this bot acts as shooter/grabber
          if (index % 2 === 0) {
            // Find another bot to look at
            const target = bot.nearestEntity(e => e.type === 'player' && e.id !== bot.entity.id);
            if (target) {
              bot.lookAt(target.position.offset(0, 1.6, 0));
              // Right click (grab)
              bot.activateItem();
              await new Promise(r => setTimeout(r, 200));

              // Scroll hotbar (adjust grab distance)
              bot.setQuickBarSlot((bot.quickBarSlot + 1) % 9);
              await new Promise(r => setTimeout(r, 200));

              // Left click (throw)
              bot.swingArm('right');
              await new Promise(r => setTimeout(r, 300));
            }
          } else {
            // If odd index, move around as target
            bot.setControlState('jump', true);
            await new Promise(r => setTimeout(r, 200));
            bot.setControlState('jump', false);
            await new Promise(r => setTimeout(r, 300));
          }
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
    console.log('[scenario:physics-gun] Teardown...');
    try {
      await rcon.send('clear @a');
    } catch (e) {}
  }
};
