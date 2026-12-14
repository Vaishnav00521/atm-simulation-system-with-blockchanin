// Starts the packaged API for the end-to-end tests
import { spawn } from 'node:child_process';
import { readdirSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const jar = readdirSync(join(root, 'target')).find((name) => name.endsWith('.jar'));
if (!jar) {
  throw new Error('No jar in target/. Run: ./mvnw package -DskipTests');
}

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
], { cwd: root, stdio: 'inherit' });

api.on('exit', (code) => process.exit(code ?? 1));
['SIGINT', 'SIGTERM'].forEach((signal) => process.on(signal, () => api.kill(signal)));
