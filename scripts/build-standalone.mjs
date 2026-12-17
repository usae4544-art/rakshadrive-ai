import fs from 'node:fs/promises';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(__dirname, '..');
const PUBLIC_DIR = path.join(ROOT, 'public');

const MODULE_ORDER = [
  'i18n.js',
  'config.js',
  'state-machine.js',
  'detectors.js',
  'audio.js',
  'geo-places.js',
  'dispatcher.js',
  'app.js',
];

function stripModuleSyntax(source) {
  // Remove single-line and multi-line local imports
  let out = source.replace(/^import\s+[\s\S]*?from\s+['"]\.\/[^'"]+['"];\s*$/gm, '');
  out = out.replace(/^export\s+(?=(const|let|var|function|async\s+function|class)\b)/gm, '');
  return out.trim();
}

export async function buildStandalone() {
  const html = await fs.readFile(path.join(PUBLIC_DIR, 'index.html'), 'utf8');
  const css = await fs.readFile(path.join(PUBLIC_DIR, 'css/styles.css'), 'utf8');
  const logoBuf = await fs.readFile(path.join(PUBLIC_DIR, 'assets/logo-96.png'));
  const logoDataUri = `data:image/png;base64,${logoBuf.toString('base64')}`;

  const jsChunks = [];
  for (const file of MODULE_ORDER) {
    const raw = await fs.readFile(path.join(PUBLIC_DIR, 'js', file), 'utf8');
    jsChunks.push(`// === ${file} ===\n${stripModuleSyntax(raw)}`);
  }

  const combinedJs = `(function() {\n'use strict';\n${jsChunks.join('\n\n')}\n})();`;

  // Verify bundled JS parses cleanly without syntax errors
  new vm.Script(combinedJs);

  let standaloneHtml = html
    .replace('<link rel="manifest" href="./manifest.webmanifest" />\n', '')
    .replaceAll('./assets/logo-96.png', logoDataUri)
    .replaceAll('./assets/icon-192.png', logoDataUri)
    .replace(
      '<link rel="stylesheet" href="./css/styles.css" />',
      `<style>\n${css}\n  </style>`
    )
    .replace(
      '<script type="module" src="./js/app.js"></script>',
      `<script>\n${combinedJs}\n  </script>`
    );

  const outPath = path.join(PUBLIC_DIR, 'rakshadrive-standalone.html');
  await fs.writeFile(outPath, standaloneHtml, 'utf8');

  const androidAssetDir = path.join(ROOT, 'android-app/app/src/main/assets/www');
  await fs.mkdir(androidAssetDir, { recursive: true });
  await fs.writeFile(path.join(androidAssetDir, 'index.html'), standaloneHtml, 'utf8');

  return outPath;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const out = await buildStandalone();
  const stat = await fs.stat(out);
  console.log(`Built standalone bundle: ${out} (${Math.round(stat.size / 1024)} KB)`);
}
