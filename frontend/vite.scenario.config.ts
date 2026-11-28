import {defineConfig, mergeConfig} from 'vite'
import base from './vite.config'

// Retained scenario preview; its backend is separate from the business service.
export default defineConfig(env => mergeConfig(base(env), {
  server: {port: 4184, https: undefined, proxy: {'/api': `http://127.0.0.1:${process.env.SCENARIO_BACKEND_PORT || '8082'}`}},
  preview: {port: 4183, https: undefined, proxy: {'/api': `http://127.0.0.1:${process.env.SCENARIO_BACKEND_PORT || '8082'}`}},
}))
