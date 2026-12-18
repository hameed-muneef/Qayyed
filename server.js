import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = Number(process.env.DEFAULT_APP_PORT) || 3000;
const HOST = '0.0.0.0';

const PUBLIC_DIR = path.join(__dirname, 'public');
const INDEX_FILE = path.join(PUBLIC_DIR, 'index.html');
const ASSETS_DIRS = [
  path.join(PUBLIC_DIR, 'assets'),
  path.join(__dirname, 'app', 'src', 'main', 'res', 'drawable-nodpi'),
];
const FONTS_DIRS = [
  path.join(PUBLIC_DIR, 'fonts'),
  path.join(__dirname, 'app', 'src', 'main', 'res', 'font'),
];

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
  '.webp': 'image/webp',
  '.ttf': 'font/ttf',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
};

function resolveSafeFile(baseDir, relPath) {
  const normalizedBase = path.resolve(baseDir);
  const candidate = path.resolve(normalizedBase, relPath.replace(/^\/+/, ''));
  if (candidate !== normalizedBase && !candidate.startsWith(normalizedBase + path.sep)) {
    return null;
  }
  try {
    const stat = fs.statSync(candidate);
    if (stat.isFile()) return candidate;
  } catch {
    // File does not exist in this base directory
  }
  return null;
}

const SPA_STATIC_ROUTES = new Set([
  '/',
  '/home',
  '/debts',
  '/customers',
  '/suppliers',
  '/collection',
  '/budgets',
  '/more',
  '/cashbook',
  '/rates',
  '/settings',
  '/backup',
  '/security',
  '/license',
  '/about',
  '/welcome',
  '/modechoice',
  '/newtx',
  '/addparty',
  '/addentry',
  '/addcash',
  '/search',
  '/editlog',
  '/sharedbox',
  '/currencies',
  '/keyrecovery',
]);

function isKnownSpaRoute(decoded) {
  const clean = decoded.length > 1 ? decoded.replace(/\/+$/, '') : decoded;
  if (SPA_STATIC_ROUTES.has(clean)) return true;
  if (/^\/(party|entry|allocate)\/[A-Za-z0-9_-]+$/.test(clean)) return true;
  return false;
}

function findFile(pathname) {
  let decoded;
  try {
    decoded = decodeURIComponent(pathname);
  } catch {
    return { filePath: null, statusCode: 404 };
  }

  if (decoded.startsWith('/assets/')) {
    const sub = decoded.slice('/assets/'.length);
    for (const dir of ASSETS_DIRS) {
      const hit = resolveSafeFile(dir, sub);
      if (hit) return { filePath: hit, statusCode: 200 };
    }
    return { filePath: null, statusCode: 404 };
  }

  if (decoded.startsWith('/fonts/')) {
    const sub = decoded.slice('/fonts/'.length);
    for (const dir of FONTS_DIRS) {
      const hit = resolveSafeFile(dir, sub);
      if (hit) return { filePath: hit, statusCode: 200 };
    }
    return { filePath: null, statusCode: 404 };
  }

  if (decoded !== '/' && decoded !== '') {
    const hit = resolveSafeFile(PUBLIC_DIR, decoded);
    if (hit) return { filePath: hit, statusCode: 200 };
  }

  if (isKnownSpaRoute(decoded || '/')) {
    return { filePath: INDEX_FILE, statusCode: 200 };
  }

  return { filePath: INDEX_FILE, statusCode: 404 };
}

const server = http.createServer((req, res) => {
  if (req.method !== 'GET' && req.method !== 'HEAD') {
    res.writeHead(405, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('Method Not Allowed');
    return;
  }

  let url;
  try {
    url = new URL(req.url || '/', 'http://localhost');
  } catch {
    res.writeHead(400, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('Bad Request');
    return;
  }

  const { filePath, statusCode } = findFile(url.pathname);

  if (!filePath) {
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('Not Found');
    return;
  }

  const ext = path.extname(filePath).toLowerCase();
  const contentType = MIME_TYPES[ext] || 'application/octet-stream';

  fs.readFile(filePath, (err, data) => {
    if (err) {
      res.writeHead(500, { 'Content-Type': 'text/plain; charset=utf-8' });
      res.end('Internal Server Error');
      return;
    }
    const headers = {
      'Content-Type': contentType,
      'Content-Length': data.length,
    };
    if (ext === '.html') {
      headers['Cache-Control'] = 'no-store';
    }
    res.writeHead(statusCode, headers);
    if (req.method === 'HEAD') {
      res.end();
    } else {
      res.end(data);
    }
  });
});

server.listen(PORT, HOST, () => {
  console.log(`Server listening on http://${HOST}:${PORT}`);
});

