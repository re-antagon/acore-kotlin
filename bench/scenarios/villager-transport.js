/**
 * Scenario: Villager Transportation Realistic Stress Test
 * Target: org.antagon.acore.feature.entity.VillagerTransportListener
 */
module.exports = {
  name: 'villager-transport',
  description: 'Stress test: verified mounting/dismounting cycles with camels, carpeted llamas, and villagers',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:villager-transport] Setting up environment and llama registry...');
    await rcon.send('gamerule doMobSpawning false');
    await rcon.send('gamerule doDaylightCycle false');
    await rcon.send('time set noon');
    await rcon.send('weather clear');
    await rcon.send('kill @e[type=!player]');

    // Spawn 20 llamas with carpets to populate knownLlamas registry
    for (let i = -5; i <= 5; i++) {
      await rcon.send(`summon llama ${i * 2} 64 8 {Tame:1b,DecorItem:{id:"minecraft:red_carpet",Count:1b}}`);
    }
  },

  async setupAfterBots(rcon, bots) {
    console.log(`[scenario:villager-transport] Spawning dedicated camel & villager pairs for all ${bots.length} bots...`);
    for (let i = 0; i < bots.length; i++) {
      const name = bots[i].username;
      await rcon.send(`execute at ${name} run summon camel ~1.5 ~ ~ {Tame:1b,SaddleItem:{id:"minecraft:saddle",Count:1b}}`);
      await rcon.send(`execute at ${name} run summon villager ~2.0 ~ ~`);
    }
  },

  async run(bot, index, rcon) {
    let running = true;

    const safeMount = (entity) => {
      return new Promise((resolve) => {
        if (bot.vehicle) {
          resolve(true);
          return;
        }
        let done = false;
        const timer = setTimeout(() => {
          if (!done) {
            done = true;
            bot.removeListener('mount', onMount);
            resolve(false);
          }
        }, 1200);

        const onMount = () => {
          if (!done) {
            done = true;
            clearTimeout(timer);
            resolve(true);
          }
        };

        bot.once('mount', onMount);
        try {
          bot.mount(entity);
        } catch (e) {
          clearTimeout(timer);
          bot.removeListener('mount', onMount);
          resolve(false);
        }
      });
    };

    const safeDismount = () => {
      return new Promise((resolve) => {
        if (!bot.vehicle) {
          resolve(true);
          return;
        }
        let done = false;
        const timer = setTimeout(() => {
          if (!done) {
            done = true;
            bot.removeListener('dismount', onDismount);
            resolve(false);
          }
        }, 1200);

        const onDismount = () => {
          if (!done) {
            done = true;
            clearTimeout(timer);
            resolve(true);
          }
        };

        bot.once('dismount', onDismount);
        try {
          bot.dismount();
        } catch (e) {
          clearTimeout(timer);
          bot.removeListener('dismount', onDismount);
          resolve(false);
        }
      });
    };

    const loop = async () => {
      // Stagger start
      await new Promise(r => setTimeout(r, (index % 5) * 200));

      while (running) {
        try {
          // 1. Find nearest camel
          const camel = bot.nearestEntity(e => e.name === 'camel' && e.position.distanceTo(bot.entity.position) < 5);
          if (camel) {
            const mounted = await safeMount(camel);
            if (mounted) {
              // Wait for VillagerTransportListener onVehicleEnter or camelTask to mount villager
              await new Promise(r => setTimeout(r, 400));

              // 2. Right-click nearby villager to trigger onPlayerInteractEntity (dismount & teleport)
              const villager = bot.nearestEntity(e => e.name === 'villager' && e.position.distanceTo(bot.entity.position) < 4.5);
              if (villager) {
                bot.lookAt(villager.position.offset(0, 1.0, 0));
                bot.activateEntity(villager);
                await new Promise(r => setTimeout(r, 200));
              }

              // 3. Dismount camel safely
              await safeDismount();
              await new Promise(r => setTimeout(r, 200));
            }
          }

          // Short pause before next interaction
          await new Promise(r => setTimeout(r, 300));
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
    console.log('[scenario:villager-transport] Cleaning up entities...');
    try {
      await rcon.send('kill @e[type=camel]');
      await rcon.send('kill @e[type=llama]');
      await rcon.send('kill @e[type=villager]');
    } catch (e) {}
  }
};
