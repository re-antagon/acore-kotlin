/**
 * Scenario: Lightning Conversion
 * Target: org.antagon.acore.feature.blocks.LightningConversionListener
 */
module.exports = {
  name: 'lightning-conv',
  description: 'Summons rapid lightning bolts over sand/red sand to test conversion to glass',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:lightning-conv] Setting up sand field...');
    await rcon.send('fill -5 64 -5 5 64 5 sand');
    await rcon.send('tp @a 0 66 0');
  },

  async run(bot, index, rcon) {
    let running = true;

    // Periodically summon lightning bolts via RCON while bots run around
    if (index === 0) {
      const strikeLoop = async () => {
        while (running) {
          try {
            const rx = Math.floor(Math.random() * 8) - 4;
            const rz = Math.floor(Math.random() * 8) - 4;
            await rcon.send(`summon lightning_bolt ${rx} 65 ${rz}`);
            await new Promise(r => setTimeout(r, 600));
          } catch (e) {
            await new Promise(r => setTimeout(r, 1000));
          }
        }
      };
      strikeLoop();
    }

    return () => {
      running = false;
    };
  },

  async teardown(rcon) {
    console.log('[scenario:lightning-conv] Teardown...');
    try {
      await rcon.send('fill -6 63 -6 6 66 6 air');
    } catch (e) {}
  }
};
