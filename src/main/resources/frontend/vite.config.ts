import { configDefaults, defineConfig } from 'vitest/config'
import type { Connect, Plugin } from 'vite'
import react from '@vitejs/plugin-react'
import path from 'path'
import type { ServerResponse } from 'node:http'
import { fileURLToPath } from 'url'
import cspStyleAttributePlugin from './build/csp-style-attribute-plugin.mjs'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const apiTarget = process.env.VITE_API_PROXY_TARGET || process.env.API_PROXY_TARGET || 'http://127.0.0.1:8080'
const cspReportOnlyProbeEnabled = process.env.QA_CSP_REPORT_ONLY === 'true'
const strictCspReportOnly = [
  "default-src 'self'",
  "base-uri 'self'",
  "object-src 'none'",
  "frame-ancestors 'none'",
  "form-action 'self'",
  "script-src 'self'",
  "style-src 'self'",
  "style-src-attr 'report-sample'",
  "img-src 'self' data: blob:",
  "font-src 'self' data:",
  "connect-src 'self' ws:",
  "worker-src 'self' blob:",
  'report-uri /__qa/csp-reports',
].join('; ')
const mutatingMethods = new Set(['POST', 'PUT', 'PATCH', 'DELETE'])
const normalizeModuleId = (id: string): string => id.replaceAll('\\', '/')
const isSseRequest = (request: Connect.IncomingMessage): boolean => {
  const accept = request.headers.accept
  const normalizedAccept = Array.isArray(accept) ? accept.join(',') : accept ?? ''
  return normalizedAccept.toLowerCase().includes('text/event-stream')
}

const prepareSseProxyRequest = (proxyReq: import('node:http').ClientRequest) => {
  proxyReq.setHeader('Accept', 'text/event-stream')
  proxyReq.setHeader('Cache-Control', 'no-cache')
  proxyReq.setHeader('Connection', 'keep-alive')
  proxyReq.removeHeader('origin')
}

const prepareSseProxyResponse = (proxyRes: import('node:http').IncomingMessage) => {
  proxyRes.headers['cache-control'] = 'no-cache, no-transform'
  proxyRes.headers['x-accel-buffering'] = 'no'
}

const readRequestBody = (request: Connect.IncomingMessage): Promise<Buffer> => new Promise((resolve, reject) => {
  const chunks: Buffer[] = []
  request.on('data', (chunk: Buffer | string) => chunks.push(Buffer.from(chunk)))
  request.on('end', () => resolve(Buffer.concat(chunks)))
  request.on('error', reject)
})

const cspReportProbe = (): Plugin => {
  const reports: unknown[] = []

  return {
    name: 'csp-report-probe',
    configureServer(server) {
      if (!cspReportOnlyProbeEnabled) {
        return
      }

      server.middlewares.use(async (
        request: Connect.IncomingMessage,
        response: ServerResponse,
        next: Connect.NextFunction,
      ) => {
        const requestUrl = request.url ?? ''
        if (requestUrl !== '/__qa/csp-reports') {
          next()
          return
        }

        if (request.method === 'DELETE') {
          reports.length = 0
          response.statusCode = 204
          response.end()
          return
        }

        if (request.method === 'GET') {
          response.statusCode = 200
          response.setHeader('content-type', 'application/json; charset=utf-8')
          response.setHeader('cache-control', 'no-store')
          response.end(JSON.stringify(reports))
          return
        }

        if (request.method === 'POST') {
          try {
            const body = await readRequestBody(request)
            reports.push(JSON.parse(body.toString('utf8')))
            response.statusCode = 204
            response.end()
          } catch {
            response.statusCode = 400
            response.end()
          }
          return
        }

        response.statusCode = 405
        response.setHeader('allow', 'DELETE, GET, POST')
        response.end()
      })
    },
  }
}

const devApiMutationProxy = (): Plugin => ({
  name: 'dev-api-mutation-proxy',
  configureServer(server) {
    server.middlewares.use(async (request: Connect.IncomingMessage, response: ServerResponse, next: Connect.NextFunction) => {
      const requestUrl = request.url ?? ''
      const method = request.method ?? ''

      if (!requestUrl.startsWith('/api/') || !mutatingMethods.has(method) || isSseRequest(request)) {
        next()
        return
      }

      try {
        const body = await readRequestBody(request)
        const headers = new Headers()
        Object.entries(request.headers).forEach(([key, value]) => {
          const lowerKey = key.toLowerCase()
          if (
            !value
            || lowerKey === 'host'
            || lowerKey === 'connection'
            || lowerKey === 'content-length'
            || lowerKey === 'expect'
            || lowerKey === 'origin'
            || lowerKey === 'referer'
            || lowerKey.startsWith('sec-fetch-')
          ) {
            return
          }
          if (Array.isArray(value)) {
            value.forEach((item) => headers.append(key, item))
          } else {
            headers.set(key, value)
          }
        })

        const upstream = await fetch(`${apiTarget}${requestUrl}`, {
          method,
          headers,
          body: body.length > 0 ? body : undefined,
        })
        const payload = Buffer.from(await upstream.arrayBuffer())
        console.error(`[dev-api-mutation-proxy] ${method} ${requestUrl} -> ${upstream.status}; ${payload.length} bytes; ${upstream.headers.get('content-type') ?? 'no-content-type'}; final=${upstream.url}`)
        response.statusCode = upstream.status
        const headersWithSetCookie = upstream.headers as Headers & {
          getSetCookie?: () => string[]
        }
        const setCookies = headersWithSetCookie.getSetCookie?.() ?? []
        upstream.headers.forEach((value, key) => {
          const lowerKey = key.toLowerCase()
          if (
            lowerKey === 'connection'
            || lowerKey === 'keep-alive'
            || lowerKey === 'transfer-encoding'
            || lowerKey === 'content-length'
            || (lowerKey === 'set-cookie' && setCookies.length > 0)
          ) {
            return
          }
          response.setHeader(key, value)
        })
        if (setCookies.length > 0) {
          response.setHeader('set-cookie', setCookies)
        }
        response.setHeader('content-length', String(payload.length))
        response.end(payload)
      } catch (error) {
        console.error('[dev-api-mutation-proxy]', error)
        response.statusCode = 502
        response.setHeader('content-type', 'application/json')
        response.end(JSON.stringify({ message: error instanceof Error ? error.message : 'Dev API proxy failed' }))
      }
    })
  },
})

export default defineConfig(({ command }) => ({
  root: __dirname,
  // В собранном приложении Spring раздаёт фронтенд из /assets/.
  // При локальной разработке корневая база нужна для прямого открытия SPA-маршрутов
  // и быстрой проверки интерфейса без пересборки контейнера.
  base: command === 'serve' ? '/' : '/assets/',
  plugins: [
    react({
      babel: {
        plugins: [cspStyleAttributePlugin],
      },
    }),
    cspReportProbe(),
    devApiMutationProxy(),
  ],
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setupDom.ts'],
    // Complex Fluent UI interactions can exceed Vitest's 5 s default when the
    // full JSDOM suite runs concurrently on constrained developer/CI hosts.
    testTimeout: 15_000,
    // Playwright owns the real-backend browser suite. Importing those specs in
    // Vitest produces zero-test suites and false failures before a browser starts.
    exclude: [...configDefaults.exclude, 'e2e/**', 'e2e-real/**'],
  },
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  server: {
    headers: cspReportOnlyProbeEnabled
      ? { 'Content-Security-Policy-Report-Only': strictCspReportOnly }
      : undefined,
    proxy: {
      '/api/v1/orchestrator/ask-stream': {
        target: apiTarget,
        changeOrigin: true,
        rewrite: (path) => path,
        configure: (proxy) => {
          proxy.on('proxyReq', prepareSseProxyRequest)
          proxy.on('proxyRes', prepareSseProxyResponse)
        },
      },
      '/api/v1/chat/stream': {
        target: apiTarget,
        changeOrigin: true,
        rewrite: (path) => path,
        configure: (proxy) => {
          proxy.on('proxyReq', prepareSseProxyRequest)
          proxy.on('proxyRes', prepareSseProxyResponse)
        },
      },
      '/api': {
        target: apiTarget,
        changeOrigin: true,
        headers: {
          connection: 'close',
        },
      },
      // SSE endpoint with special configuration
      '/api/tms/enrichment/progress/stream': {
        target: apiTarget,
        changeOrigin: true,
        rewrite: (path) => path,
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq) => {
            // Set SSE specific headers
            proxyReq.setHeader('Accept', 'text/event-stream')
            proxyReq.setHeader('Cache-Control', 'no-cache')
            proxyReq.setHeader('Connection', 'keep-alive')
          })
        },
      },
    },
  },
  build: {
    outDir: path.resolve(__dirname, '../static/assets'),
    emptyOutDir: true,
    manifest: true,
    chunkSizeWarningLimit: 2500,
    rollupOptions: {
      input: {
        main: path.resolve(__dirname, './src/main.tsx'),
      },
      output: {
        entryFileNames: `[name].js`,
        // The SPA shell cache-busts the fixed main entry. Lazy chunks and their CSS must carry
        // content hashes themselves; otherwise a deployment can load a fresh shell with stale
        // route code (most visibly the chat runtime) from the browser cache.
        chunkFileNames: `[name]-[hash].js`,
        assetFileNames: assetInfo => assetInfo.name === 'main.css'
          ? `[name].[ext]`
          : `[name]-[hash].[ext]`,
        manualChunks(id: string) {
          const moduleId = normalizeModuleId(id)
          // Vite's dynamic-import helper is shared by the shell and every lazy
          // route. Keep it independent so Rollup cannot attach that tiny runtime
          // module to a heavy feature vendor chunk (and make it eager by proxy).
          if (moduleId.includes('vite/preload-helper')) {
            return 'runtime-preload'
          }
          if (!moduleId.includes('/node_modules/')) {
            return undefined
          }
          if (moduleId.includes('/node_modules/lucide-react/') || moduleId.includes('/node_modules/react-icons/') || moduleId.includes('/node_modules/@ant-design/icons')) {
            return 'vendor-icons'
          }
          if (moduleId.includes('/node_modules/react/') || moduleId.includes('/node_modules/react-dom/') || moduleId.includes('/node_modules/react-router-dom/') || moduleId.includes('/node_modules/scheduler/')) {
            return 'vendor-react'
          }
          if (moduleId.includes('/node_modules/@tanstack/') || moduleId.includes('/node_modules/zustand/')) {
            return 'vendor-state'
          }
          if (moduleId.includes('/node_modules/@fluentui/') || moduleId.includes('/node_modules/@griffel/') || moduleId.includes('/node_modules/tabster/')) {
            return 'vendor-fluent'
          }
          if (moduleId.includes('/node_modules/antd/') || moduleId.includes('/node_modules/@ant-design/') || moduleId.includes('/node_modules/@rc-component/') || moduleId.includes('/node_modules/rc-') || moduleId.includes('/node_modules/@emotion/') || moduleId.includes('/node_modules/dayjs/')) {
            return 'vendor-antd'
          }
          if (moduleId.includes('/node_modules/lexical/') || moduleId.includes('/node_modules/@lexical/') || moduleId.includes('/node_modules/yjs/') || moduleId.includes('/node_modules/lib0/')) {
            return 'vendor-editor'
          }
          if (moduleId.includes('/node_modules/react-markdown/') || moduleId.includes('/node_modules/react-syntax-highlighter/') || moduleId.includes('/node_modules/remark-') || moduleId.includes('/node_modules/refractor/') || moduleId.includes('/node_modules/prismjs/') || moduleId.includes('/node_modules/lowlight/') || moduleId.includes('/node_modules/micromark') || moduleId.includes('/node_modules/mdast-') || moduleId.includes('/node_modules/hast-') || moduleId.includes('/node_modules/unist-') || moduleId.includes('/node_modules/vfile') || moduleId.includes('/node_modules/property-information/') || moduleId.includes('/node_modules/space-separated-tokens/') || moduleId.includes('/node_modules/comma-separated-tokens/') || moduleId.includes('/node_modules/stringify-entities/') || moduleId.includes('/node_modules/decode-named-character-reference/')) {
            return 'vendor-markdown'
          }
          if (moduleId.includes('/node_modules/recharts/') || moduleId.includes('/node_modules/d3-') || moduleId.includes('/node_modules/d3/') || moduleId.includes('/node_modules/victory-vendor/')) {
            return 'vendor-charts'
          }
          return undefined
        }
      }
    },
  }
}))
