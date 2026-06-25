import { defineConfig } from 'vitest/config'
import type { Connect, Plugin } from 'vite'
import react from '@vitejs/plugin-react'
import path from 'path'
import type { ServerResponse } from 'node:http'
import { fileURLToPath } from 'url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const apiTarget = process.env.VITE_API_PROXY_TARGET || process.env.API_PROXY_TARGET || 'http://127.0.0.1:8080'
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
            || lowerKey === 'cookie'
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
        response.statusCode = upstream.status
        upstream.headers.forEach((value, key) => {
          const lowerKey = key.toLowerCase()
          if (lowerKey === 'connection' || lowerKey === 'keep-alive' || lowerKey === 'transfer-encoding' || lowerKey === 'content-length') {
            return
          }
          response.setHeader(key, value)
        })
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

export default defineConfig({
  root: __dirname,
  base: '/assets/',
  plugins: [react(), devApiMutationProxy()],
  test: {
    environment: 'jsdom',
  },
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  server: {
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
        chunkFileNames: `[name].js`,
        assetFileNames: `[name].[ext]`,
        manualChunks(id: string) {
          const moduleId = normalizeModuleId(id)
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
})
