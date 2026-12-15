/*
 * Builds the app, then runs the screenshot tests in the official Linux Playwright image, with
 * the repository mounted. Extra arguments go to Playwright: -- --update-snapshots, for example.
 */
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';
import { readFileSync } from 'node:fs';

const frontend = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..');
const repository = resolve(frontend, '..');
const version = JSON.parse(readFileSync(resolve(repository, 'node_modules/@playwright/test/package.json'), 'utf8')).version;

// npm is a script on Windows and needs a shell; docker does not, which keeps paths with spaces whole
const run = (command, args, cwd) => {
  const result = spawnSync(command, args, { cwd, stdio: 'inherit', shell: command === 'npm' && process.platform === 'win32' });
  if (result.status !== 0) process.exit(result.status ?? 1);
};

run('npm', ['run', 'build'], frontend);
run('docker', [
  'run', '--rm', '--ipc=host',
  '-v', `${repository}:/work`,
  '-w', '/work/frontend',
  `mcr.microsoft.com/playwright:v${version}-noble`,
  'npx', 'playwright', 'test', '-c', 'playwright.visual.config.js', ...process.argv.slice(2),
], repository);
