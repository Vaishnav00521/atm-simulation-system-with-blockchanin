/*
 * Serves the built app (frontend/dist) for the screenshot tests, as nginx would: files as they
 * are, and index.html for every other path. No dependencies, so it runs in the Linux test image.
 */
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname, join, normalize } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../../dist/', import.meta.url));
const port = Number(process.env.PORT || 4173);
const TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript',
  '.css': 'text/css',
  '.svg': 'image/svg+xml',
  '.woff2': 'font/woff2',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
};

createServer(async (request, response) => {
  const path = normalize(decodeURIComponent(new URL(request.url, 'http://x').pathname)).replace(/^([/\\])+/, '');
  const file = join(root, path);
  try {
    if (!file.startsWith(root) || !extname(file)) throw new Error('not a file');
    const body = await readFile(file);
    response.writeHead(200, { 'Content-Type': TYPES[extname(file)] ?? 'application/octet-stream' });
    response.end(body);
  } catch {
    response.writeHead(200, { 'Content-Type': TYPES['.html'] });
    response.end(await readFile(join(root, 'index.html')));
  }
}).listen(port, () => console.log(`Serving dist on http://localhost:${port}`));
