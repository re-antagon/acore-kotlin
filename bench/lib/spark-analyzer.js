const fs = require('fs');
const path = require('path');

class SparkAnalyzer {
  constructor(rcon, resultsDir = path.resolve(__dirname, '..', 'results')) {
    this.rcon = rcon;
    this.resultsDir = resultsDir;
    if (!fs.existsSync(this.resultsDir)) {
      fs.mkdirSync(this.resultsDir, { recursive: true });
    }
  }

  async startProfiling() {
    console.log('[spark] Starting profiler...');
    try {
      await this.rcon.send('spark profiler start');
    } catch (err) {
      console.warn(`[spark] Warning starting profiler: ${err.message}`);
    }
  }

  async getMetrics() {
    let tps = 'N/A';
    let mspt = 'N/A';
    try {
      const rawTps = await this.rcon.send('tps');
      tps = rawTps.replace(/§[0-9a-fk-or]/gi, '').trim();
    } catch (e) {}
    try {
      const rawMspt = await this.rcon.send('mspt');
      mspt = rawMspt.replace(/§[0-9a-fk-or]/gi, '').trim();
    } catch (e) {}
    return { tps, mspt };
  }

  async stopProfiling(scenarioName) {
    console.log('[spark] Stopping profiler and gathering server metrics...');
    try {
      await this.rcon.send('spark profiler stop');
    } catch (err) {
      console.warn(`[spark] Error stopping profiler: ${err.message}`);
    }

    const metrics = await this.getMetrics();
    console.log(`[spark] TPS: ${metrics.tps}`);
    console.log(`[spark] MSPT:\n${metrics.mspt}`);

    const timestamp = new Date().toISOString().replace(/[:.]/g, '-');
    const resultFile = path.join(this.resultsDir, `${scenarioName}-${timestamp}.txt`);
    
    const fullReport = [
      `=== SPARK BENCHMARK REPORT: ${scenarioName} ===`,
      `Timestamp: ${new Date().toISOString()}`,
      `\n--- TPS ---`,
      metrics.tps,
      `\n--- MSPT (Tick Times) ---`,
      metrics.mspt
    ].join('\n');

    fs.writeFileSync(resultFile, fullReport, 'utf8');

    return {
      scenarioName,
      timestamp,
      metrics,
      resultFile
    };
  }
}

module.exports = SparkAnalyzer;
