/**
 * Scenario: Daily Streak & SQLite Queries
 * Target: org.antagon.acore.feature.streak.StreakListener & StreakManager
 */
module.exports = {
  name: 'streak',
  description: 'Bots query and claim daily streaks, stressing SQLite database locks and caching',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:streak] Setting up streak test...');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          // Chat /streak or command
          bot.chat('/streak');
          await new Promise(r => setTimeout(r, 800));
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

  async teardown(rcon) {}
};
