/**
 * Scenario: Anvil Launch & Fall Damage
 * Target: org.antagon.acore.feature.anvil.AnvilFallListener & PistonLaunchAnvilListener
 */
module.exports = {
  name: 'anvil',
  description: 'Spawns falling anvils and piston launchers to stress anvil collision and launch events',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:anvil] Setting up anvil fall and launch rigs...');
    await rcon.send('fill -3 64 -3 3 64 3 obsidian');
    await rcon.send('tp @a 0 65 0');
    
    // Spawn falling anvils periodically
    for (let x = -2; x <= 2; x++) {
      for (let z = -2; z <= 2; z++) {
        await rcon.send(`setblock ${x} 75 ${z} anvil`);
      }
    }
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          // Bots run around under the anvils
          bot.setControlState('forward', true);
          bot.setControlState('jump', true);
          await new Promise(r => setTimeout(r, 400));
          bot.setControlState('forward', false);
          bot.setControlState('back', true);
          await new Promise(r => setTimeout(r, 400));
          bot.setControlState('back', false);
          bot.setControlState('jump', false);
          await new Promise(r => setTimeout(r, 200));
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
    console.log('[scenario:anvil] Teardown...');
    try {
      await rcon.send('fill -4 63 -4 4 80 4 air');
    } catch (e) {}
  }
};
