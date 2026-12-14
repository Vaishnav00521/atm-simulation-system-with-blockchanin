// A throwaway PostgreSQL in Docker for the end-to-end tests
import { execFileSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const CONTAINER = 'global-atm-e2e-db';
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');

const docker = (args, env) => execFileSync('docker', args, {
  env: { ...process.env, ...env },
  stdio: ['ignore', 'pipe', 'pipe'],
}).toString().trim();

export const removeDatabase = () => {
  try {
    docker(['rm', '-f', '-v', CONTAINER]);
  } catch {
    // there was none
  }
};

/** Starts an empty database and returns the settings the API needs to use it. */
export const startDatabase = async () => {
  removeDatabase();
  const env = {
    POSTGRES_PASSWORD: randomBytes(24).toString('hex'),
    APP_DB_PASSWORD: randomBytes(24).toString('hex'),
  };
  // The passwords go through the environment, so that they are not in any command line
  docker(['run', '-d', '--name', CONTAINER, '-p', '127.0.0.1::5432',
    '-e', 'POSTGRES_DB=atm', '-e', 'POSTGRES_USER=atm_owner',
    '-e', 'POSTGRES_PASSWORD', '-e', 'APP_DB_PASSWORD',
    '-v', `${join(root, 'backend', 'db', 'init')}:/docker-entrypoint-initdb.d:ro`,
    'postgres:17-alpine'], env);

  const deadline = Date.now() + 90_000;
  for (;;) {
    try {
      // Over TCP, which is only open once initialisation has finished
      docker(['exec', CONTAINER, 'pg_isready', '-h', '127.0.0.1', '-U', 'atm_owner', '-d', 'atm']);
      break;
    } catch (error) {
      if (Date.now() > deadline) throw error;
      await new Promise((ready) => setTimeout(ready, 500));
    }
  }

  const port = docker(['port', CONTAINER, '5432/tcp']).split('\n')[0].split(':').pop();
  return {
    DB_URL: `jdbc:postgresql://127.0.0.1:${port}/atm`,
    DB_USER: 'atm_app',
    DB_PASSWORD: env.APP_DB_PASSWORD,
    DB_OWNER_USER: 'atm_owner',
    DB_OWNER_PASSWORD: env.POSTGRES_PASSWORD,
  };
};
