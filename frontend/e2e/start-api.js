// Starts the packaged API, with a throwaway database, for the end-to-end tests
import { spawn } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { mkdtempSync, readdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { removeDatabase, startDatabase } from './database.js';

const backend = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..', 'backend');
const jar = readdirSync(join(backend, 'target')).find((name) => name.endsWith('.jar'));
if (!jar) {
  throw new Error('No jar in backend/target/. In backend/ run: ./mvnw package -DskipTests');
}

const database = await startDatabase();

const api = spawn('java', ['-jar', join(backend, 'target', jar),
  // Many accounts are made from one address here
  '--app.rate-limit.credentials-per-ip=1000',
  '--app.rate-limit.passkeys-per-ip=1000',
  '--app.rate-limit.precheck-per-ip=1000',
  '--app.rate-limit.otp-per-ip=1000',
  '--app.rate-limit.requests-per-ip=10000',
  '--app.rate-limit.requests-per-account=10000',
  '--app.rate-limit.all-requests-per-ip=100000',
  '--app.rate-limit.registrations-per-ip-per-day=1000',
  '--app.rate-limit.exports-per-account=100',
  '--app.attack-guard.strikes=1000',
], {
  cwd: backend,
  stdio: 'inherit',
  env: {
    ...process.env,
    ...database,
    // Keys of its own, so that a developer's .env (read by the local profile) plays no part
    JWT_SECRET: randomBytes(64).toString('base64'),
    VAULT_AES_KEY: randomBytes(32).toString('base64'),
    VAULT_AES_KEY_PREVIOUS: '',
    VAULT_KEY_VERSION: '1',
    ADMIN_USERNAME: '',
    GEMINI_API_KEY: '',
    // A new database starts a new ledger, so it must not meet an older run's checkpoints
    LEDGER_CHECKPOINT_FILE: join(mkdtempSync(join(tmpdir(), 'atm-e2e-')), 'checkpoints.log'),
  },
});

api.on('exit', (code) => {
  removeDatabase();
  process.exit(code ?? 1);
});
['SIGINT', 'SIGTERM'].forEach((signal) => process.on(signal, () => api.kill(signal)));
