/**
 * Scenario: Referral System
 * Target: org.antagon.acore.feature.referral.ReferralListener & ReferralManager
 */
module.exports = {
  name: 'referral',
  description: 'Bots execute referral code commands and link operations',
  defaultBots: 100,
  durationSeconds: 60,

  async setup(rcon) {
    console.log('[scenario:referral] Setting up referral test...');
  },

  async run(bot, index, rcon) {
    let running = true;

    const loop = async () => {
      while (running) {
        try {
          bot.chat('/link TEST_CODE_' + index);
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

  async teardown(rcon) {}
};
