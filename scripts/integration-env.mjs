// Adds to .env the values the two apps need to run together, where they are missing.
// Existing values are left alone, and no value is ever printed: only the names of what was added.
//   node scripts/integration-env.mjs
import { randomBytes } from 'node:crypto';
import { appendFileSync, existsSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const file = join(dirname(fileURLToPath(import.meta.url)), '..', '.env');
const hex = (bytes) => randomBytes(bytes).toString('hex');
const base64 = (bytes) => randomBytes(bytes).toString('base64');

const needed = {
  // The bank (the same values as docker-compose.yml)
  DB_OWNER_PASSWORD: () => hex(24),
  DB_PASSWORD: () => hex(24),
  JWT_SECRET: () => base64(48),
  VAULT_AES_KEY: () => base64(32),
  // The Cashflow Platform
  CASHFLOW_DB_PASSWORD: () => hex(24),
  OTP_PEPPER: () => hex(32),
  // One secret for each direction of the link between them
  BANK_TO_CASHFLOW_SECRET: () => base64(32),
  CASHFLOW_TO_BANK_SECRET: () => base64(32),
};

const text = existsSync(file) ? readFileSync(file, 'utf8') : '';
const present = new Set(
  text.split(/\r?\n/).map((line) => line.match(/^([A-Z0-9_]+)=(.+)$/)?.[1]).filter(Boolean),
);

const added = Object.keys(needed).filter((name) => !present.has(name));
if (added.length > 0) {
  const lines = added.map((name) => `${name}=${needed[name]()}`);
  const separator = text === '' || text.endsWith('\n') ? '' : '\n';
  appendFileSync(file, `${separator}${lines.join('\n')}\n`);
}
console.log(added.length === 0 ? '.env already has everything.' : `Added to .env: ${added.join(', ')}`);
