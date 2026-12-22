const { spawn } = require('child_process');
const fs = require('fs');

const jfrFile = '/mnt/d/_coding/acore-kotlin/bench/results/villager-transport-1792255815923.jfr';
const targetPackage = 'org/antagon/acore';

console.log('Spawning jfr print...');
const child = spawn('jfr', ['print', '--json', '--events', 'jdk.ExecutionSample,jdk.ObjectAllocationInNewTLAB,jdk.ObjectAllocationOutsideTLAB,jdk.GCPhasePause,jdk.GCHeapSummary', jfrFile]);

let buffer = '';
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

child.stdout.on('data', (chunk) => {
  buffer += chunk.toString();
  
  // Find event delimiters
  let startIndex;
  while ((startIndex = buffer.indexOf('{\n      "type": "jdk.')) !== -1 || (startIndex = buffer.indexOf('{\r\n      "type": "jdk.')) !== -1) {
    // Look for the end of this event: "    }," or "    }"
    // Find next event or end
    const nextStart1 = buffer.indexOf('{\n      "type": "jdk.', startIndex + 10);
    const nextStart2 = buffer.indexOf('{\r\n      "type": "jdk.', startIndex + 10);
    let nextStart = -1;
    if (nextStart1 !== -1 && nextStart2 !== -1) nextStart = Math.min(nextStart1, nextStart2);
    else nextStart = nextStart1 !== -1 ? nextStart1 : nextStart2;

    if (nextStart === -1) {
      // If we don't have the next start yet, check if it's the last event
      const endBlock = buffer.indexOf('    }\n  ]\n}', startIndex);
      if (endBlock !== -1) {
        const eventStr = buffer.slice(startIndex, endBlock + 5).trim();
        parseSingleEvent(eventStr);
        buffer = '';
      }
      break;
    }

    let eventStr = buffer.slice(startIndex, nextStart).trim();
    if (eventStr.endsWith(',')) eventStr = eventStr.slice(0, -1);
    parseSingleEvent(eventStr);
    buffer = buffer.slice(nextStart);
  }
});

function parseSingleEvent(str) {
  try {
    const ev = JSON.parse(str);
    const type = ev.type;
    const values = ev.values || {};

    if (type === 'jdk.ExecutionSample') {
      totalSamples++;
      const frames = values.stackTrace?.frames || [];
      let matched = false;
      for (const frame of frames) {
        const className = frame.method?.type?.name || '';
        if (className.includes(targetPackage)) {
          matched = true;
          const methodName = `${className}.${frame.method?.name || 'unknown'}`;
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
        const className = frame.method?.type?.name || '';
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
        const durStr = values.duration;
        if (typeof durStr === 'number') durMs = durStr / 1000000;
        else if (typeof durStr === 'string' && durStr.startsWith('PT')) {
          const secMatch = durStr.match(/PT(?:([0-9.]+)S)/);
          if (secMatch) durMs = parseFloat(secMatch[1]) * 1000;
        }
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
  } catch (e) {
    // ignore malformed split
  }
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

  fs.writeFileSync('./results/villager-transport-100bots-jfr-report.json', JSON.stringify(result, null, 2));
  console.log('SUCCESS_RESULT:');
  console.log(JSON.stringify(result, null, 2));
});
