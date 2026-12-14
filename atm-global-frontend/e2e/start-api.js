// Starts the packaged API, with a throwaway database, for the end-to-end tests
import { spawn } from 'node:child_process';
import { mkdtempSync, readdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { removeDatabase, startDatabase } from './database.js';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const jar = readdirSync(join(root, 'target')).find((name) => name.endsWith('.jar'));
if (!jar) {
  throw new Error('No jar in target/. Run: ./mvnw package -DskipTests');
}

const database = await startDatabase();

const api = spawn('java', ['-jar', join(root, 'target', jar),
  // Many accounts are made from one address here
  '--app.rate-limit.credentials-per-ip=1000',
  '--app.rate-limit.passkeys-per-ip=1000',
  '--app.rate-limit.precheck-per-ip=1000',
  '--app.rate-limit.requests-per-ip=10000',
  '--app.rate-limit.requests-per-account=10000',
  '--app.rate-limit.all-requests-per-ip=100000',
  '--app.rate-limit.registrations-per-ip-per-day=1000',
  '--app.rate-limit.exports-per-account=100',
], {
  cwd: root,
  stdio: 'inherit',
  env: {
    ...process.env,
    ...database,
    // A new database starts a new ledger, so it must not meet an older run's checkpoints
    LEDGER_CHECKPOINT_FILE: join(mkdtempSync(join(tmpdir(), 'atm-e2e-')), 'checkpoints.log'),
  },
});

api.on('exit', (code) => {
  removeDatabase();
  process.exit(code ?? 1);
});
['SIGINT', 'SIGTERM'].forEach((signal) => process.on(signal, () => api.kill(signal)));
