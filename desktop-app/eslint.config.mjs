import js from '@eslint/js'
import { defineConfig, globalIgnores } from 'eslint/config'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'
import globals from 'globals'
import tseslint from 'typescript-eslint'

export default defineConfig(
  globalIgnores(['out/', 'dist/', 'release/', 'node_modules/']),
  js.configs.recommended,
  tseslint.configs.recommended,
  {
    files: ['src/main/**/*.ts', 'src/preload/**/*.ts', 'tooling/**/*.ts', '*.config.{ts,mts,mjs}'],
    languageOptions: { globals: globals.node },
  },
  {
    files: ['src/renderer/**/*.{ts,tsx}'],
    extends: [reactHooks.configs.flat.recommended, reactRefresh.configs.vite],
    languageOptions: { globals: globals.browser },
    rules: {
      // DA-3: một api client duy nhất, component không gọi fetch.
      'no-restricted-globals': ['error', { name: 'fetch', message: 'Gọi REST qua lib/api (DA-3 trong desktop.md).' }],
    },
  },
  {
    files: ['src/renderer/lib/api/**/*.ts'],
    rules: { 'no-restricted-globals': 'off' },
  },
  {
    // Component shadcn/ui sinh bằng CLI export kèm biến thể; bảng route và test không phải module component.
    files: ['src/renderer/components/ui/**/*.tsx', 'src/renderer/app/routes.tsx', 'src/renderer/**/*.test.tsx'],
    rules: { 'react-refresh/only-export-components': 'off' },
  },
)
