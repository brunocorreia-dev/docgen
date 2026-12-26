import { fileURLToPath, URL } from 'node:url';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    css: true,
    include: ['src/**/*.test.{ts,tsx}', 'dev/**/*.test.ts', 'scripts/**/*.test.{ts,mjs}'],
    coverage: {
      provider: 'v8',
      reportsDirectory: './coverage',
      reporter: ['text', 'json-summary', 'lcov'],
      include: ['src/**/*.{ts,tsx}', 'dev/**/*.ts', 'scripts/**/*.mjs'],
      exclude: [
        'src/**/*.test.{ts,tsx}',
        'dev/**/*.test.ts',
        'scripts/**/*.test.{ts,mjs}',
        'src/test/**',
        'src/services/mocks/**',
        'src/main.tsx',
      ],
    },
  },
});
