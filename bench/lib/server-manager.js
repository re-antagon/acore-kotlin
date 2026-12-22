const { spawn } = require('child_process');
const path = require('path');
const fs = require('fs');

class ServerManager {
  constructor(options = {}) {
    this.serverDir = options.serverDir || path.resolve(__dirname, '..', 'server');
    this.jarPath = options.jarPath || path.join(this.serverDir, 'paper-1.21.11-132.jar');
    this.memory = options.memory || '4G';
    this.cores = options.cores || 4;
    this.process = null;
    this.isReady = false;
    this.sparkUrl = null;
    this.capturedPluginLogs = [];
  }

  start() {
    return new Promise((resolve, reject) => {
      console.log(`[server] Starting Paper server in ${this.serverDir} (Memory: ${this.memory}, Cores: ${this.cores})...`);
      
      const args = [
        `-Xms${this.memory}`,
        `-Xmx${this.memory}`,
        `-XX:ActiveProcessorCount=${this.cores}`,
        '-XX:+UseG1GC',
        '-XX:+ParallelRefProcEnabled',
        '-XX:MaxGCPauseMillis=200',
        '-XX:+UnlockExperimentalVMOptions',
        '-XX:+DisableExplicitGC',
        '-XX:+AlwaysPreTouch',
        '-Dterminal.jline=false',
        '-Dterminal.ansi=true',
        '-jar',
        this.jarPath,
        '--nogui'
      ];

      this.process = spawn('java', args, {
        cwd: this.serverDir,
        stdio: ['pipe', 'pipe', 'pipe']
      });

      let startupLogs = '';

      this.process.stdout.on('data', (data) => {
        const text = data.toString();
        startupLogs += text;
        // Print relevant server messages
        const lines = text.split('\n');
        for (const line of lines) {
          const trimmed = line.trim();
          if (trimmed.includes('https://spark.lucko.me/')) {
            const match = trimmed.match(/https:\/\/spark\.lucko\.me\/[A-Za-z0-9]+/);
            if (match) {
              this.sparkUrl = match[0];
            }
          }
          if (trimmed.includes('[acore]')) {
            this.capturedPluginLogs.push(trimmed);
          }
          if (trimmed.includes('Done (') || trimmed.includes('Acore') || trimmed.includes('spark') || trimmed.includes('WARN') || trimmed.includes('ERROR')) {
            console.log(`[server-log] ${trimmed}`);
          }
        }

        if (text.includes('Done (') && !this.isReady) {
          this.isReady = true;
          console.log('[server] Paper server is READY and accepting connections!');
          resolve();
        }
      });

      this.process.stderr.on('data', (data) => {
        console.error(`[server-err] ${data.toString().trim()}`);
      });

      this.process.on('error', (err) => {
        console.error('[server] Process error:', err);
        reject(err);
      });

      this.process.on('close', (code) => {
        console.log(`[server] Paper server stopped with exit code: ${code}`);
        this.isReady = false;
        this.process = null;
      });

      // Timeout safety (2 minutes max for initial world generation)
      setTimeout(() => {
        if (!this.isReady) {
          reject(new Error('[server] Startup timeout exceeded (120s).'));
        }
      }, 120000);
    });
  }

  stop() {
    return new Promise((resolve) => {
      if (!this.process) {
        resolve();
        return;
      }
      console.log('[server] Stopping Paper server gracefully...');
      this.process.stdin.write('stop\n');
      
      const checkInterval = setInterval(() => {
        if (!this.process) {
          clearInterval(checkInterval);
          resolve();
        }
      }, 500);

      setTimeout(() => {
        if (this.process) {
          console.warn('[server] Server did not stop within 20s, killing process...');
          try {
            this.process.kill('SIGKILL');
          } catch (e) {}
          clearInterval(checkInterval);
          this.process = null;
          resolve();
        }
      }, 20000);
    });
  }
}

module.exports = ServerManager;
