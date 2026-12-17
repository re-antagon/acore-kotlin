const JfrManager = require('./lib/jfr-manager');
const fs = require('fs');

const jfr = new JfrManager();
const result = jfr.analyze('./results/villager-transport-1792255815923.jfr');
fs.writeFileSync('./results/jfr_parsed_100bots.json', JSON.stringify(result, null, 2));
console.log('Done parsing JFR');
