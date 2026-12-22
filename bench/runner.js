const fs = require('fs');
const path = require('path');
const ServerManager = require('./lib/server-manager');
const RconClient = require('./lib/rcon');
const BotFactory = require('./lib/bot-factory');
const SparkAnalyzer = require('./lib/spark-analyzer');
const JfrManager = require('./lib/jfr-manager');
const { setupServer } = require('./server/setup-server');

// Discover all scenarios
const SCENARIOS_DIR = path.join(__dirname, 'scenarios');
const scenarios = {};
for (const file of fs.readdirSync(SCENARIOS_DIR)) {
  if (file.endsWith('.js')) {
    const key = file.replace('.js', '');
    scenarios[key] = require(path.join(SCENARIOS_DIR, file));
  }
}

function printUsage() {
  console.log(`
Acore Performance Benchmarking Harness
======================================
Usage:
  node runner.js --module <module-name> [options]
  node runner.js --list

Options:
  --module <name>      Scenario/module to benchmark
  --bots <number>      Number of concurrent mineflayer bots (default from scenario)
  --duration <seconds> Duration of the benchmark test in seconds (default from scenario)
  --keep-server        Do not stop the server after the test finishes
  --server-only        Start the Paper server and exit (useful for manual testing)

Available Modules:
${Object.keys(scenarios).map(k => `  - ${k.padEnd(20)} : ${scenarios[k].description || ''}`).join('\n')}
`);
}

function parseArgs() {
  const args = process.argv.slice(2);
  const options = {
    module: null,
    bots: null,
    duration: null,
    keepServer: false,
    serverOnly: false,
    list: false
  };

  for (let i = 0; i < args.length; i++) {
    const arg = args[i];
    if (arg === '--list') options.list = true;
    else if (arg === '--keep-server') options.keepServer = true;
    else if (arg === '--server-only') options.serverOnly = true;
    else if (arg === '--module' && args[i + 1]) options.module = args[++i];
    else if (arg === '--bots' && args[i + 1]) options.bots = parseInt(args[++i], 10);
    else if (arg === '--duration' && args[i + 1]) options.duration = parseInt(args[++i], 10);
  }

  return options;
}

async function runBenchmark() {
  const options = parseArgs();

  if (options.list) {
    printUsage();
    return;
  }

  const moduleName = options.module || 'villager-transport';
  const scenario = scenarios[moduleName];

  if (!scenario && !options.serverOnly) {
    console.error(`[error] Unknown module/scenario: "${moduleName}"`);
    printUsage();
    process.exit(1);
  }

  console.log(`\n======================================================`);
  console.log(` Starting Benchmark: ${moduleName.toUpperCase()}`);
  if (scenario) {
    console.log(` Description: ${scenario.description}`);
  }
  console.log(`======================================================\n`);

  // 1. Ensure server and plugin are set up
  await setupServer();

  // 2. Start Paper server
  const server = new ServerManager();
  await server.start();

  // 3. Connect RCON
  const rcon = new RconClient();
  await rcon.connect();

  if (options.serverOnly) {
    console.log('[runner] Server-only mode active. Server is ready.');
    return;
  }

  const spark = new SparkAnalyzer(rcon);
  const botFactory = new BotFactory();

  const botCount = options.bots || scenario.defaultBots || 100;
  const duration = options.duration || scenario.durationSeconds || 60;

  let stopScenarioLoops = [];

  try {
    // 4. Initial Baseline
    console.log('\n[runner] Gathering baseline server metrics...');
    const baseline = await spark.getMetrics();
    console.log(`[baseline TPS]  : ${baseline.tps}`);
    console.log(`[baseline MSPT] : ${baseline.mspt}\n`);

    // 5. Scenario Setup
    if (scenario.setup) {
      console.log(`[runner] Executing scenario setup for "${moduleName}"...`);
      await scenario.setup(rcon);
    }

    // Reset captured logs so we only measure events during benchmark load
    server.capturedPluginLogs = [];

    // 6. Start Spark Profiler
    await spark.startProfiling();

    // 7. Spawn Bots
    console.log(`[runner] Launching ${botCount} Mineflayer bots...`);
    const bots = await botFactory.spawnBatch(botCount);

    if (scenario.setupAfterBots) {
      console.log(`[runner] Executing setupAfterBots for "${moduleName}"...`);
      await scenario.setupAfterBots(rcon, bots);
    }

    // 8. Start JFR Flight Recording for Load Phase
    const jfr = new JfrManager({ targetPackage: 'org.antagon.acore' });
    const jfrTimestamp = Date.now();
    const jfrFile = path.join(spark.resultsDir, `${moduleName}-${jfrTimestamp}.jfr`);
    const jfrActive = jfr.start(server.process.pid);

    // 9. Run Bot Loops
    console.log(`[runner] Running scenario behavior across all ${bots.length} bots for ${duration}s...`);
    for (let i = 0; i < bots.length; i++) {
      if (scenario.run) {
        const cleanup = await scenario.run(bots[i], i, rcon);
        if (typeof cleanup === 'function') {
          stopScenarioLoops.push(cleanup);
        }
      }
    }

    // 10. Benchmark Duration Progress
    const startTime = Date.now();
    for (let sec = 1; sec <= duration; sec++) {
      await new Promise(r => setTimeout(r, 1000));
      process.stdout.write(`\r[bench] Progress: ${sec}/${duration}s elapsed...`);
    }
    process.stdout.write('\n');

    // 11. Stop Loops & Disconnect Bots
    console.log('[runner] Stopping load generation...');
    for (const stopFn of stopScenarioLoops) {
      try { stopFn(); } catch (e) {}
    }
    botFactory.disconnectAll();

    // 12. Stop JFR Recording
    if (jfrActive) {
      jfr.stop(server.process.pid, jfrFile);
    }

    // Wait 2s for world to settle
    await new Promise(r => setTimeout(r, 2000));

    // 13. Stop Spark Profiler and Collect Report
    const report = await spark.stopProfiling(moduleName);

    // Wait for Spark upload to complete and URL to be printed (up to 10s)
    for (let i = 0; i < 20 && !server.sparkUrl; i++) {
      await new Promise(r => setTimeout(r, 500));
    }

    const sparkUrl = server.sparkUrl || 'N/A';
    const pluginLogs = server.capturedPluginLogs;

    // 14. Analyze JFR Recording
    let jfrAnalysis = null;
    if (jfrActive && fs.existsSync(jfrFile)) {
      jfrAnalysis = jfr.analyze(jfrFile);
    }

    // 15. Scenario Teardown
    if (scenario.teardown) {
      console.log(`[runner] Running teardown for "${moduleName}"...`);
      await scenario.teardown(rcon);
    }

    // Save Markdown summary report
    const timestamp = new Date().toISOString().replace(/[:.]/g, '-');
    const mdReportFile = path.join(spark.resultsDir, `${moduleName}-${timestamp}.md`);
    
    let jfrMd = '';
    if (jfrAnalysis) {
      const topCpuRows = jfrAnalysis.cpu.topMethods.length > 0
        ? jfrAnalysis.cpu.topMethods.slice(0, 8).map(m => `| \`${m.method}\` | ${m.samples} | ${m.percent}% |`).join('\n')
        : '| *No CPU samples captured in target package* | - | - |';

      const topAllocClassRows = jfrAnalysis.allocations.topClasses.length > 0
        ? jfrAnalysis.allocations.topClasses.slice(0, 8).map(c => `| \`${c.className}\` | ${c.mb} MB | ${c.percent}% |`).join('\n')
        : '| *No allocations captured in target package* | - | - |';

      const topAllocMethodRows = jfrAnalysis.allocations.topMethods.length > 0
        ? jfrAnalysis.allocations.topMethods.slice(0, 8).map(m => `| \`${m.method}\` | ${m.mb} MB | ${m.percent}% |`).join('\n')
        : '| *No allocations captured in target package* | - | - |';

      jfrMd = [
        `## Module Profiling (JFR HotSpot Analysis)`,
        `Target package: \`${jfrAnalysis.targetPackage}\``,
        ``,
        `### 1. CPU Usage by Module`,
        `- **Module CPU Share**: **${jfrAnalysis.cpu.modulePercent}%** (${jfrAnalysis.cpu.moduleSamples} / ${jfrAnalysis.cpu.totalSamples} total JVM samples)`,
        ``,
        `| Method | Samples | % of Module CPU |`,
        `|---|---|---|`,
        topCpuRows,
        ``,
        `### 2. Memory Allocations (RAM Pressure)`,
        `- **Total JVM Allocations**: ${jfrAnalysis.allocations.totalAllocMb} MB`,
        `- **Module Total Allocations**: **${jfrAnalysis.allocations.moduleAllocMb} MB** (${jfrAnalysis.allocations.modulePercent}% of all allocations)`,
        `- **Module Allocation Rate**: **${(parseFloat(jfrAnalysis.allocations.moduleAllocMb) / duration).toFixed(2)} MB/sec**`,
        ``,
        `#### Top Allocated Types by Module`,
        `| Class | Allocated | % of Module Allocations |`,
        `|---|---|---|`,
        topAllocClassRows,
        ``,
        `#### Top Allocating Methods in Module`,
        `| Method | Allocated | % |`,
        `|---|---|---|`,
        topAllocMethodRows,
        ``,
        `### 3. Garbage Collector (GC)`,
        `- **GC Collections**: **${jfrAnalysis.gc.count}** runs`,
        `- **Total GC Pause Time**: **${jfrAnalysis.gc.totalPauseMs} ms**`,
        `- **Max Single GC Pause**: **${jfrAnalysis.gc.maxPauseMs} ms**`,
        ``,
        `### 4. Heap RAM Usage`,
        `- **Used Heap**: **${jfrAnalysis.heap.minUsedMb} MB** -> peak **${jfrAnalysis.heap.maxUsedMb} MB**`,
        ``
      ].join('\n');
    }

    const mdContent = [
      `# Benchmark Report: ${moduleName.toUpperCase()}`,
      `- **Date**: ${new Date().toISOString()}`,
      `- **Concurrent Bots**: ${botCount}`,
      `- **Duration**: ${duration}s`,
      `- **Spark Profiler URL**: ${sparkUrl !== 'N/A' ? `[${sparkUrl}](${sparkUrl})` : 'Not uploaded'}`,
      `- **JFR Recording**: \`${jfrFile}\``,
      ``,
      jfrMd,
      `## Server TPS & MSPT`,
      `| Metric | Baseline | Under Load |`,
      `|---|---|---|`,
      `| **TPS** | \`${baseline.tps}\` | \`${report.metrics.tps}\` |`,
      `| **MSPT (Avg/Min/Max)** | \`${baseline.mspt}\` | \`${report.metrics.mspt}\` |`,
      ``,
      `## Plugin Event Invocations During Load`,
      `Total Acore event occurrences (under load only): **${pluginLogs.length}**`,
      ``,
      '```',
      pluginLogs.join('\n'),
      '```'
    ].join('\n');

    fs.writeFileSync(mdReportFile, mdContent, 'utf8');

    console.log('\n======================================================');
    console.log(` BENCHMARK COMPLETE: ${moduleName.toUpperCase()}`);
    if (jfrAnalysis) {
      console.log(` Module CPU Share    : ${jfrAnalysis.cpu.modulePercent}% (${jfrAnalysis.cpu.moduleSamples} samples)`);
      console.log(` Module Allocations  : ${jfrAnalysis.allocations.moduleAllocMb} MB (${(parseFloat(jfrAnalysis.allocations.moduleAllocMb) / duration).toFixed(2)} MB/s)`);
      console.log(` GC Collections      : ${jfrAnalysis.gc.count} (total pause: ${jfrAnalysis.gc.totalPauseMs}ms, max: ${jfrAnalysis.gc.maxPauseMs}ms)`);
      console.log(` Heap Used (RAM)     : ${jfrAnalysis.heap.minUsedMb} MB -> ${jfrAnalysis.heap.maxUsedMb} MB`);
    }
    console.log(` Logged Acore Events : ${pluginLogs.length}`);
    console.log(` Spark Viewer URL    : ${sparkUrl}`);
    console.log(` Markdown Report     : ${mdReportFile}`);
    console.log('======================================================\n');

  } catch (err) {
    console.error('[runner] Benchmark error:', err);
  } finally {
    await rcon.disconnect();
    if (!options.keepServer) {
      await server.stop();
    } else {
      console.log('[runner] Server kept alive (--keep-server).');
    }
  }
}

if (require.main === module) {
  runBenchmark().catch(err => {
    console.error('[runner] Fatal error:', err);
    process.exit(1);
  });
}

module.exports = { runBenchmark, scenarios };
