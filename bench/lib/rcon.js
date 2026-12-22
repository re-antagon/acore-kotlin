const { Rcon } = require('rcon-client');

class RconClient {
  constructor(options = {}) {
    this.host = options.host || '127.0.0.1';
    this.port = options.port || 25575;
    this.password = options.password || 'benchpass';
    this.rcon = null;
  }

  async connect(retries = 10, delayMs = 1000) {
    for (let i = 0; i < retries; i++) {
      try {
        this.rcon = await Rcon.connect({
          host: this.host,
          port: this.port,
          password: this.password,
          timeout: 10000
        });
        console.log('[rcon] Connected successfully to Paper server RCON.');
        return;
      } catch (err) {
        if (i === retries - 1) {
          throw new Error(`[rcon] Failed to connect after ${retries} attempts: ${err.message}`);
        }
        await new Promise(r => setTimeout(r, delayMs));
      }
    }
  }

  async send(command) {
    if (!this.rcon) {
      throw new Error('[rcon] Not connected. Call connect() first.');
    }
    const response = await this.rcon.send(command);
    return response.trim();
  }

  async disconnect() {
    if (this.rcon) {
      try {
        await this.rcon.end();
      } catch (e) {}
      this.rcon = null;
      console.log('[rcon] Disconnected from RCON.');
    }
  }
}

module.exports = RconClient;
