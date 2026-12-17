const { execSync, spawn } = require('child_process');
const fs = require('fs');
const path = require('path');

class JfrManager {
  constructor(options = {}) {
    this.targetPackage = options.targetPackage || 'org.antagon.acore';
  }

  start(pid) {
    console.log(`[jfr] Starting JFR recording on PID ${pid} with profile settings + allocation profiling...`);
    try {
      const output = execSync(`jcmd ${pid} JFR.start name=bench settings=profile jdk.ObjectAllocationInNewTLAB#enabled=true jdk.ObjectAllocationOutsideTLAB#enabled=true jdk.ExecutionSample#period=10ms`, { encoding: 'utf8' });
      console.log(`[jfr] ${output.trim()}`);
      return true;
    } catch (err) {
      console.error(`[jfr] Failed to start JFR: ${err.message}`);
      return false;
    }
  }

  stop(pid, outputFile) {
    console.log(`[jfr] Stopping JFR and dumping to: ${outputFile}...`);
    try {
      const output = execSync(`jcmd ${pid} JFR.stop name=bench filename="${outputFile}"`, { encoding: 'utf8' });
      console.log(`[jfr] ${output.trim()}`);
      return true;
    } catch (err) {
      console.error(`[jfr] Failed to stop JFR: ${err.message}`);
      return false;
    }
  }

  analyze(jfrFile) {
    console.log(`[jfr] Parsing JFR events from ${jfrFile}...`);
    const eventsToQuery = [
      'jdk.ExecutionSample',
      'jdk.ObjectAllocationInNewTLAB',
      'jdk.ObjectAllocationOutsideTLAB',
      'jdk.GarbageCollection',
      'jdk.GCPhasePause',
      'jdk.GCHeapSummary'
    ].join(',');

    let jsonRaw = '';
    try {
      jsonRaw = execSync(`jfr print --json --events "${eventsToQuery}" "${jfrFile}"`, {
        maxBuffer: 200 * 1024 * 1024,
        encoding: 'utf8'
      });
    } catch (err) {
      console.error(`[jfr] Error reading JFR data: ${err.message}`);
      return null;
    }

    let parsed;
    try {
      parsed = JSON.parse(jsonRaw);
    } catch (err) {
      console.error(`[jfr] Error parsing JFR JSON: ${err.message}`);
      return null;
    }

    const recordingEvents = parsed.recording?.events || [];
    console.log(`[jfr] Processing ${recordingEvents.length} recorded events...`);

    const targetDot = this.targetPackage.replace(/\//g, '.');
    const targetSlash = this.targetPackage.replace(/\./g, '/');

    const isTarget = (typeName) => {
      if (!typeName) return false;
      return typeName.includes(targetDot) || typeName.includes(targetSlash);
    };

    const parseDurationMs = (val) => {
      if (typeof val === 'number') return val / 1000000;
      if (typeof val === 'string') {
        const match = val.match(/PT(?:([0-9.]+)S)?/);
        if (match && match[1]) return parseFloat(match[1]) * 1000;
      }
      return 0;
    };

    // 1. CPU Samples
    let totalCpuSamples = 0;
    let moduleCpuSamples = 0;
    const methodSamples = {};

    // 2. Memory Allocations
    let totalAllocBytes = 0;
    let moduleAllocBytes = 0;
    const moduleAllocClasses = {};
    const moduleAllocMethods = {};

    // 3. Garbage Collection
    let gcCount = 0;
    let totalGcPauseMs = 0;
    let maxGcPauseMs = 0;
    const gcCauses = {};

    // 4. Heap RAM Summary
    let minHeapUsedMb = Infinity;
    let maxHeapUsedMb = 0;

    for (const ev of recordingEvents) {
      const type = ev.type;
      const values = ev.values || {};

      // --- CPU ExecutionSample ---
      if (type === 'jdk.ExecutionSample') {
        totalCpuSamples++;
        const frames = values.stackTrace?.frames || [];
        let hitFrame = null;

        for (const frame of frames) {
          const method = frame.method;
          const typeName = method?.type?.name;
          if (typeName && isTarget(typeName)) {
            const cleanClass = typeName.replace(/\//g, '.');
            hitFrame = `${cleanClass}.${method.name}`;
            break;
          }
        }

        if (hitFrame) {
          moduleCpuSamples++;
          methodSamples[hitFrame] = (methodSamples[hitFrame] || 0) + 1;
        }
      }

      // --- Memory Allocations ---
      else if (type === 'jdk.ObjectAllocationInNewTLAB' || type === 'jdk.ObjectAllocationOutsideTLAB') {
        const allocSize = values.allocationSize || values.tlabSize || 0;
        totalAllocBytes += allocSize;

        const frames = values.stackTrace?.frames || [];
        let hitFrame = null;
        for (const frame of frames) {
          const method = frame.method;
          const typeName = method?.type?.name;
          if (typeName && isTarget(typeName)) {
            const cleanClass = typeName.replace(/\//g, '.');
            hitFrame = `${cleanClass}.${method.name}`;
            break;
          }
        }

        if (hitFrame) {
          moduleAllocBytes += allocSize;
          const rawClass = values.objectClass?.name || 'unknown';
          const cleanClass = rawClass.replace(/\//g, '.');
          moduleAllocClasses[cleanClass] = (moduleAllocClasses[cleanClass] || 0) + allocSize;
          moduleAllocMethods[hitFrame] = (moduleAllocMethods[hitFrame] || 0) + allocSize;
        }
      }

      // --- Garbage Collection ---
      else if (type === 'jdk.GarbageCollection') {
        gcCount++;
        const name = values.name || 'GC';
        const cause = values.cause || 'Unknown';
        gcCauses[cause] = (gcCauses[cause] || 0) + 1;
      }
      else if (type === 'jdk.GCPhasePause') {
        const durationMs = parseDurationMs(values.duration);
        totalGcPauseMs += durationMs;
        if (durationMs > maxGcPauseMs) {
          maxGcPauseMs = durationMs;
        }
      }

      // --- Heap Memory ---
      else if (type === 'jdk.GCHeapSummary') {
        const heapUsed = values.heapUsed || 0;
        const usedMb = heapUsed / (1024 * 1024);
        if (usedMb < minHeapUsedMb) minHeapUsedMb = usedMb;
        if (usedMb > maxHeapUsedMb) maxHeapUsedMb = usedMb;
      }
    }

    const moduleCpuPercent = totalCpuSamples > 0 ? ((moduleCpuSamples / totalCpuSamples) * 100).toFixed(2) : '0.00';
    const moduleAllocMb = (moduleAllocBytes / (1024 * 1024)).toFixed(2);
    const totalAllocMb = (totalAllocBytes / (1024 * 1024)).toFixed(2);
    const moduleAllocPercent = totalAllocBytes > 0 ? ((moduleAllocBytes / totalAllocBytes) * 100).toFixed(2) : '0.00';

    // Sort Top CPU Methods
    const topCpuMethods = Object.entries(methodSamples)
      .sort((a, b) => b[1] - a[1])
      .map(([m, count]) => ({
        method: m,
        samples: count,
        percent: ((count / moduleCpuSamples) * 100).toFixed(1)
      }));

    // Sort Top Allocated Classes
    const topAllocClasses = Object.entries(moduleAllocClasses)
      .sort((a, b) => b[1] - a[1])
      .map(([c, bytes]) => ({
        className: c,
        mb: (bytes / (1024 * 1024)).toFixed(2),
        percent: ((bytes / moduleAllocBytes) * 100).toFixed(1)
      }));

    // Sort Top Allocating Methods
    const topAllocMethods = Object.entries(moduleAllocMethods)
      .sort((a, b) => b[1] - a[1])
      .map(([m, bytes]) => ({
        method: m,
        mb: (bytes / (1024 * 1024)).toFixed(2),
        percent: ((bytes / moduleAllocBytes) * 100).toFixed(1)
      }));

    return {
      targetPackage: this.targetPackage,
      cpu: {
        totalSamples: totalCpuSamples,
        moduleSamples: moduleCpuSamples,
        modulePercent: moduleCpuPercent,
        topMethods: topCpuMethods
      },
      allocations: {
        totalAllocMb,
        moduleAllocMb,
        modulePercent: moduleAllocPercent,
        topClasses: topAllocClasses,
        topMethods: topAllocMethods
      },
      gc: {
        count: gcCount,
        totalPauseMs: totalGcPauseMs.toFixed(2),
        maxPauseMs: maxGcPauseMs.toFixed(2),
        causes: gcCauses
      },
      heap: {
        minUsedMb: minHeapUsedMb === Infinity ? 0 : minHeapUsedMb.toFixed(1),
        maxUsedMb: maxHeapUsedMb.toFixed(1)
      }
    };
  }
}

module.exports = JfrManager;
