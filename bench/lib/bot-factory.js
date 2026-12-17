const mineflayer = require('mineflayer');

class BotFactory {
  constructor(options = {}) {
    this.host = options.host || '127.0.0.1';
    this.port = options.port || 25565;
    this.version = options.version !== undefined ? options.version : false; // false = auto-detect
    this.bots = [];
  }

  createBot(name) {
    return new Promise((resolve, reject) => {
      console.log(`[bot-factory] Connecting bot: ${name}...`);
      
      const bot = mineflayer.createBot({
        host: this.host,
        port: this.port,
        username: name,
        version: this.version,
        checkTimeoutInterval: 60000
      });

      const timeout = setTimeout(() => {
        try { bot.end(); } catch (e) {}
        reject(new Error(`[bot-factory] Bot ${name} spawn timeout (25s)`));
      }, 25000);

      bot.once('spawn', () => {
        clearTimeout(timeout);
        this.bots.push(bot);
        console.log(`[bot-factory] Bot ${name} spawned successfully at ${bot.entity?.position}`);
        resolve(bot);
      });

      bot.on('error', (err) => {
        console.error(`[bot-factory] Bot ${name} error: ${err.message}`);
      });

      bot.on('kicked', (reason) => {
        console.warn(`[bot-factory] Bot ${name} kicked: ${reason}`);
      });
    });
  }

  async spawnBatch(count, prefix = 'bench_bot_', delayMs = 80) {
    console.log(`[bot-factory] Spawning ${count} bots (interval: ${delayMs}ms)...`);
    const spawned = [];
    for (let i = 1; i <= count; i++) {
      try {
        const bot = await this.createBot(`${prefix}${i}`);
        spawned.push(bot);
      } catch (err) {
        console.warn(`[bot-factory] Could not spawn ${prefix}${i}: ${err.message}`);
      }
      if (i < count && delayMs > 0) {
        await new Promise(r => setTimeout(r, delayMs));
      }
    }
    return spawned;
  }

  disconnectAll() {
    console.log(`[bot-factory] Disconnecting ${this.bots.length} active bots...`);
    for (const bot of this.bots) {
      try {
        bot.quit();
      } catch (e) {}
    }
    this.bots = [];
  }
}

module.exports = BotFactory;
