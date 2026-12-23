import { readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import type { Plugin } from 'vite';
import { defineConfig } from 'vitest/config';

/** pdf.js loads fonts and image decoders by URL at run time, so they have to be served beside the app. */
function pdfAssets(): Plugin {
  const root = resolve(import.meta.dirname, 'node_modules/pdfjs-dist');
  const files = ['standard_fonts', 'wasm'].flatMap((dir) => readdirSync(join(root, dir)).map((f) => `${dir}/${f}`));
  return {
    name: 'pdf-assets',
    configureServer(server) {
      server.middlewares.use('/pdfjs', (req, res, next) => {
        const file = files.find((f) => req.url === `/${f}`);
        if (!file) return next();
        res.end(readFileSync(join(root, file)));
      });
    },
    generateBundle() {
      for (const f of files) {
        this.emitFile({ type: 'asset', fileName: `pdfjs/${f}`, source: readFileSync(join(root, f)) });
      }
    },
  };
}

export default defineConfig({
  plugins: [react(), tailwindcss(), pdfAssets()],
  server: { port: 5173, strictPort: true, proxy: { '/api': 'http://localhost:8080' } },
  build: { chunkSizeWarningLimit: 700 },
  test: { environment: 'jsdom', setupFiles: './src/test/setup.ts', css: false },
});
