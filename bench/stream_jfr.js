const { spawn } = require('child_process');
const fs = require('fs');
const readline = require('readline');

// Stream parse JFR json or extract statistics directly
const jfrFile = './results/villager-transport-1792255815923.jfr';
const targetPackage = 'org/antagon/acore';

console.log('Streaming jfr print...');

const child = spawn('jfr', ['print', '--json', '--events', 'jdk.ExecutionSample,jdk.ObjectAllocationInNewTLAB,jdk.ObjectAllocationOutsideTLAB,jdk.GarbageCollection,jdk.GCPhasePause,jdk.GCHeapSummary', jfrFile]);

let totalSamples = 0;
let pluginSamples = 0;
const methodSamples = {};

let totalAllocatedBytes = 0;
let pluginAllocatedBytes = 0;
const pluginAllocationsByType = {};

let gcPauseCount = 0;
let totalGcPauseMs = 0;
let maxGcPauseMs = 0;

let heapMinUsedBytes = Infinity;
let heapMaxUsedBytes = 0;

let currentEvent = null;
let braceDepth = 0;
let eventBuffer = '';

const rl = readline.createInterface({
  input: child.stdout,
  crlfDelay: Infinity
});

rl.on('line', (line) => {
  const trimmed = line.trim();
  if (trimmed.startsWith('{ "type": "jdk.')) {
    // start of an event
    currentEvent = trimmed;
  } else if (currentEvent) {
    currentEvent += ' ' + trimmed;
  }

  // quick check for complete event
  if (trimmed.endsWith('},') || trimmed.endsWith('}')) {
    if (currentEvent) {
      let clean = currentEvent;
      if (clean.endsWith(',')) clean = clean.slice(0, -1);
      try {
        const ev = JSON.parse(clean);
        processEvent(ev);
      } catch (e) {
        // partial json, continue accumulating
        return;
      }
      currentEvent = null;
    }
  }
});

function processEvent(ev) {
  const type = ev.type;
  const values = ev.values || {};

  if (type === 'jdk.ExecutionSample') {
    totalSamples++;
    const frames = values.stackTrace?.frames || [];
    let matched = false;
    for (const frame of frames) {
      const method = frame.method || {};
      const typeObj = method.type || {};
      const className = typeObj.name || '';
      if (className.includes(targetPackage)) {
        matched = true;
        const methodName = `${className}.${method.name || 'unknown'}`;
        methodSamples[methodName] = (methodSamples[methodName] || 0) + 1;
        break;
      }
    }
    if (matched) pluginSamples++;
  } else if (type === 'jdk.ObjectAllocationInNewTLAB' || type === 'jdk.ObjectAllocationOutsideTLAB') {
    const allocSize = values.allocationSize || values.tlabSize || 0;
    totalAllocatedBytes += allocSize;

    const frames = values.stackTrace?.frames || [];
    let isPluginAlloc = false;
    for (const frame of frames) {
      const method = frame.method || {};
      const typeObj = method.type || {};
      const className = typeObj.name || '';
      if (className.includes(targetPackage)) {
        isPluginAlloc = true;
        break;
      }
    }

    if (isPluginAlloc) {
      pluginAllocatedBytes += allocSize;
      const objClass = values.objectClass?.name || 'unknown';
      pluginAllocationsByType[objClass] = (pluginAllocationsByType[objClass] || 0) + allocSize;
    }
  } else if (type === 'jdk.GCPhasePause') {
    gcPauseCount++;
    let durMs = 0;
    if (values.duration) {
      durMs = parseDurationMs(values.duration);
    }
    totalGcPauseMs += durMs;
    if (durMs > maxGcPauseMs) maxGcPauseMs = durMs;
  } else if (type === 'jdk.GCHeapSummary') {
    const heapUsed = values.heapUsed || 0;
    if (heapUsed > 0) {
      if (heapUsed < heapMinUsedBytes) heapMinUsedBytes = heapUsed;
      if (heapUsed > heapMaxUsedBytes) heapMaxUsedBytes = heapUsed;
    }
  }
}

function parseDurationMs(durStr) {
  if (typeof durStr === 'number') return durStr / 1000000;
  if (typeof durStr === 'string' && durStr.startsWith('PT')) {
    const secMatch = durStr.match(/PT(?:([0-9.]+)S)/);
    if (secMatch) return parseFloat(secMatch[1]) * 1000;
  }
  return 0;
}

child.on('close', () => {
  const result = {
    cpu: {
      totalSamples,
      pluginSamples,
      pluginCpuPercent: totalSamples > 0 ? (pluginSamples / totalSamples) * 100 : 0,
      topMethods: Object.entries(methodSamples)
        .sort((a, b) => b[1] - a[1])
        .slice(0, 10)
        .map(([name, count]) => ({
          method: name.replace(/\//g, '.'),
          samples: count,
          percent: totalSamples > 0 ? (count / totalSamples) * 100 : 0
        }))
    },
    memory: {
      totalAllocatedMb: totalAllocatedBytes / (1024 * 1024),
      pluginAllocatedMb: pluginAllocatedBytes / (1024 * 1024),
      pluginAllocPercent: totalAllocatedBytes > 0 ? (pluginAllocatedBytes / totalAllocatedBytes) * 100 : 0,
      topAllocatedClasses: Object.entries(pluginAllocationsByType)
        .sort((a, b) => b[1] - a[1])
        .slice(0, 10)
        .map(([name, bytes]) => ({
          class: name.replace(/\//g, '.'),
          allocatedMb: bytes / (1024 * 1024)
        }))
    },
    gc: {
      pauseCount: gcPauseCount,
      totalPauseMs: totalGcPauseMs,
      maxPauseMs: maxGcPauseMs,
      avgPauseMs: gcPauseCount > 0 ? totalGcPauseMs / gcPauseCount : 0
    },
    heap: {
      minUsedMb: heapMinUsedBytes === Infinity ? 0 : heapMinUsedBytes / (1024 * 1024),
      maxUsedMb: heapMaxUsedBytes / (1024 * 1024)
    }
  };

  fs.writeFileSync('./results/jfr_summary_100bots.json', JSON.stringify(result, null, 2));
  console.log('JFR summary written to ./results/jfr_summary_100bots.json');
  console.log(JSON.stringify(result, null, 2));
});
