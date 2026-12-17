const fs = require('fs');
const path = require('path');
const https = require('https');

const SERVER_DIR = path.join(__dirname);
const PAPER_JAR_NAME = 'paper-1.21.11-132.jar';
const PAPER_JAR_PATH = path.join(SERVER_DIR, PAPER_JAR_NAME);
const PAPER_DOWNLOAD_URL = 'https://fill-data.papermc.io/v1/objects/5ffef465eeeb5f2a3c23a24419d97c51afd7dbb4923ff42df9a3f58bba1ccfba/paper-1.21.11-132.jar';

function downloadFile(url, dest) {
  return new Promise((resolve, reject) => {
    console.log(`[setup] Downloading Paper server from: ${url}`);
    const file = fs.createWriteStream(dest);
    
    function makeRequest(currentUrl) {
      https.get(currentUrl, (response) => {
        if (response.statusCode >= 300 && response.statusCode < 400 && response.headers.location) {
          makeRequest(response.headers.location);
          return;
        }
        if (response.statusCode !== 200) {
          reject(new Error(`Failed to download Paper: HTTP ${response.statusCode}`));
          return;
        }

        const totalBytes = parseInt(response.headers['content-length'] || '0', 10);
        let downloadedBytes = 0;
        let lastReport = 0;

        response.on('data', (chunk) => {
          downloadedBytes += chunk.length;
          const percent = totalBytes ? Math.round((downloadedBytes / totalBytes) * 100) : 0;
          if (percent >= lastReport + 20) {
            console.log(`[setup] Download progress: ${percent}% (${(downloadedBytes / 1024 / 1024).toFixed(1)} MB)`);
            lastReport = percent;
          }
        });

        response.pipe(file);

        file.on('finish', () => {
          file.close(() => {
            console.log(`[setup] Paper server downloaded successfully (${(downloadedBytes / 1024 / 1024).toFixed(1)} MB)`);
            resolve();
          });
        });
      }).on('error', (err) => {
        fs.unlink(dest, () => {});
        reject(err);
      });
    }

    makeRequest(url);
  });
}

async function setupServer() {
  if (!fs.existsSync(SERVER_DIR)) {
    fs.mkdirSync(SERVER_DIR, { recursive: true });
  }

  // 1. Download Paper jar if not present
  if (!fs.existsSync(PAPER_JAR_PATH)) {
    await downloadFile(PAPER_DOWNLOAD_URL, PAPER_JAR_PATH);
  } else {
    console.log(`[setup] Paper jar already exists at: ${PAPER_JAR_PATH}`);
  }

  // 2. Accept EULA
  fs.writeFileSync(path.join(SERVER_DIR, 'eula.txt'), 'eula=true\n');

  // 3. Setup server.properties
  const serverProperties = [
    'enable-rcon=true',
    'rcon.port=25575',
    'rcon.password=benchpass',
    'server-port=25565',
    'max-players=500',
    'online-mode=false',
    'difficulty=peaceful',
    'gamemode=creative',
    'spawn-protection=0',
    'view-distance=6',
    'simulation-distance=4',
    'allow-flight=true',
    'pvp=true',
    'network-compression-threshold=256',
    'motd=Acore Benchmark Server'
  ].join('\n');
  fs.writeFileSync(path.join(SERVER_DIR, 'server.properties'), serverProperties);

  // 4. Copy plugin
  const pluginsDir = path.join(SERVER_DIR, 'plugins');
  if (!fs.existsSync(pluginsDir)) {
    fs.mkdirSync(pluginsDir, { recursive: true });
  }

  const projectRoot = path.resolve(__dirname, '..', '..');
  const builtPlugin = path.join(projectRoot, 'build', 'libs', 'acore-1.6.jar');
  const targetPlugin = path.join(pluginsDir, 'acore.jar');

  if (fs.existsSync(builtPlugin)) {
    fs.copyFileSync(builtPlugin, targetPlugin);
    console.log(`[setup] Copied acore-1.6.jar -> ${targetPlugin}`);
  } else {
    console.warn(`[setup] Warning: ${builtPlugin} does not exist. Run gradlew shadowJar first.`);
  }

  console.log('[setup] Server setup complete.');
}

if (require.main === module) {
  setupServer().catch(err => {
    console.error('[setup] Error during setup:', err);
    process.exit(1);
  });
}

module.exports = { setupServer, PAPER_JAR_PATH, SERVER_DIR };
