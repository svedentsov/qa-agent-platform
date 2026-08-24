import { createReadStream, existsSync, readFileSync, statSync } from 'node:fs';
import { createServer } from 'node:http';
import { basename, extname, join, normalize, resolve, sep } from 'node:path';
import { performance } from 'node:perf_hooks';
import { gzipSync } from 'node:zlib';
import { chromium } from '@playwright/test';

const DEFAULT_ASSETS = resolve(process.cwd(), '..', 'static', 'assets');
const ROUTE_KEYS = {
  audit: 'src/features/audit/index.ts',
  designSystem: 'src/features/design-system/DesignSystemPage.tsx',
};
const INITIAL_ENTRY = 'src/main.tsx';
const TABLE_LABEL = 'События аудита в порядке от новых к старым';
const RECORD_COUNT = 100;
const JSON_HEADERS = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};
const CONTENT_TYPES = {
  '.css': 'text/css; charset=utf-8',
  '.gif': 'image/gif',
  '.ico': 'image/x-icon',
  '.jpeg': 'image/jpeg',
  '.jpg': 'image/jpeg',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
  '.webp': 'image/webp',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
};

const parseArguments = (argv) => {
  const parsed = {
    baselineAssets: null,
    currentAssets: DEFAULT_ASSETS,
    enforceComparison: false,
    samples: 3,
  };
  for (let index = 0; index < argv.length; index += 1) {
    const argument = argv[index];
    if (argument === '--baseline-assets') {
      parsed.baselineAssets = resolve(argv[++index]);
    } else if (argument === '--current-assets') {
      parsed.currentAssets = resolve(argv[++index]);
    } else if (argument === '--samples') {
      parsed.samples = Number(argv[++index]);
    } else if (argument === '--enforce-comparison') {
      parsed.enforceComparison = true;
    } else {
      throw new Error(`Unknown argument: ${argument}`);
    }
  }
  if (!Number.isInteger(parsed.samples) || parsed.samples < 1 || parsed.samples > 10) {
    throw new Error('--samples must be an integer between 1 and 10');
  }
  return parsed;
};

const round = (value) => Math.round(value * 10) / 10;

const median = (values) => {
  const ordered = [...values].sort((left, right) => left - right);
  const middle = Math.floor(ordered.length / 2);
  return ordered.length % 2 === 0
    ? (ordered[middle - 1] + ordered[middle]) / 2
    : ordered[middle];
};

const summarizeSamples = (samples) => {
  const keys = Object.keys(samples[0]);
  return Object.fromEntries(keys.map((key) => [
    key,
    round(median(samples.map((sample) => sample[key]))),
  ]));
};

const manifestAt = (assetsDirectory) => join(assetsDirectory, '.vite', 'manifest.json');

const readManifest = (assetsDirectory) => {
  const manifestPath = manifestAt(assetsDirectory);
  if (!existsSync(manifestPath)) {
    throw new Error(`Production manifest is missing: ${manifestPath}`);
  }
  return JSON.parse(readFileSync(manifestPath, 'utf8'));
};

const collectImportClosure = (manifest, entryKey) => {
  if (!manifest[entryKey]) {
    throw new Error(`Manifest entry is missing: ${entryKey}`);
  }
  const visited = new Set();
  const visit = (key) => {
    if (visited.has(key)) return;
    visited.add(key);
    for (const imported of manifest[key]?.imports ?? []) {
      if (manifest[imported]) visit(imported);
    }
  };
  visit(entryKey);
  return visited;
};

const javascriptFiles = (manifest, keys) => [...new Set(
  [...keys]
    .map((key) => manifest[key]?.file)
    .filter((file) => typeof file === 'string' && file.endsWith('.js')),
)];

const sizeFiles = (assetsDirectory, files) => {
  let rawBytes = 0;
  let gzipBytes = 0;
  for (const file of files) {
    const payload = readFileSync(join(assetsDirectory, file));
    rawBytes += payload.byteLength;
    gzipBytes += gzipSync(payload, { level: 9 }).byteLength;
  }
  return { files: files.length, rawBytes, gzipBytes };
};

const bundleEvidence = (assetsDirectory) => {
  const manifest = readManifest(assetsDirectory);
  const initialKeys = collectImportClosure(manifest, INITIAL_ENTRY);
  const initialFiles = javascriptFiles(manifest, initialKeys);
  const routes = Object.fromEntries(Object.entries(ROUTE_KEYS).map(([label, key]) => {
    const routeKeys = collectImportClosure(manifest, key);
    const incrementalKeys = new Set([...routeKeys].filter((item) => !initialKeys.has(item)));
    return [label, sizeFiles(assetsDirectory, javascriptFiles(manifest, incrementalKeys))];
  }));
  return {
    initialJs: sizeFiles(assetsDirectory, initialFiles),
    routes,
  };
};

const appDocument = `<!doctype html>
<html lang="ru">
  <head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>UI performance evidence</title>
    <link rel="stylesheet" href="/assets/main.css">
    <script type="module" defer src="/assets/main.js"></script>
  </head>
  <body>
    <div id="app-root"></div>
    <div id="tooltip-root"></div>
  </body>
</html>`;

const startAssetServer = async (assetsDirectory) => {
  const assetsRoot = resolve(assetsDirectory);
  const server = createServer((request, response) => {
    const requestPath = decodeURIComponent(new URL(request.url ?? '/', 'http://local').pathname);
    if (requestPath.startsWith('/assets/')) {
      const relativePath = normalize(requestPath.slice('/assets/'.length));
      const filePath = resolve(assetsRoot, relativePath);
      if (filePath !== assetsRoot && !filePath.startsWith(`${assetsRoot}${sep}`)) {
        response.writeHead(403).end();
        return;
      }
      if (!existsSync(filePath) || !statSync(filePath).isFile()) {
        response.writeHead(404).end();
        return;
      }
      response.writeHead(200, {
        'cache-control': 'no-store',
        'content-type': CONTENT_TYPES[extname(filePath)] ?? 'application/octet-stream',
      });
      createReadStream(filePath).pipe(response);
      return;
    }
    if (requestPath === '/favicon.ico') {
      response.writeHead(204).end();
      return;
    }
    response.writeHead(200, {
      'cache-control': 'no-store',
      'content-type': 'text/html; charset=utf-8',
    });
    response.end(appDocument);
  });
  await new Promise((resolvePromise, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', resolvePromise);
  });
  const address = server.address();
  if (!address || typeof address === 'string') throw new Error('Cannot resolve benchmark server port');
  return {
    baseUrl: `http://127.0.0.1:${address.port}`,
    close: () => new Promise((resolvePromise, reject) => {
      server.close((error) => (error ? reject(error) : resolvePromise()));
    }),
  };
};

const auditEvent = (index) => {
  const suffix = String(index + 1).padStart(12, '0');
  const eventId = `00000000-0000-4000-8000-${suffix}`;
  const occurredAt = new Date(Date.UTC(2026, 7, 24, 10, 0, 0) - index * 1_000).toISOString();
  return {
    eventId,
    eventType: 'auth.login.succeeded',
    schemaVersion: 1,
    category: 'SECURITY_ACCESS',
    occurredAt,
    observedAt: occurredAt,
    recordedAt: occurredAt,
    environment: 'performance-evidence',
    action: 'succeeded',
    outcome: 'SUCCESS',
    severity: 'INFO',
    summaryCode: 'audit.auth.login.succeeded',
    reasonCode: null,
    diagnosticRef: null,
    actor: { type: 'SYSTEM', id: 'authentication-gateway', displaySnapshot: 'Authentication gateway' },
    initiator: null,
    parentActor: null,
    target: { type: 'authentication-attempt', id: eventId, displaySnapshot: `Masked attempt ${index + 1}` },
    scope: { type: 'INSTANCE', id: 'platform', tenantId: null, projectId: null },
    correlation: {
      requestId: `request-${index + 1}`,
      correlationId: `correlation-${index + 1}`,
      traceId: null,
      sessionId: null,
      taskId: null,
      runId: null,
      executionId: null,
    },
    source: {
      system: 'authentication',
      recordType: 'login-attempt',
      recordId: eventId,
      sequence: index + 1,
      provenance: 'NATIVE',
    },
    dataClassification: 'SENSITIVE',
    redactionStatus: 'REDACTED',
    retentionClass: 'SECURITY_ACCESS',
  };
};

const auditEvents = Array.from({ length: RECORD_COUNT }, (_, index) => auditEvent(index));

const installApiFixtures = async (page) => {
  await page.route('**/api/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const respond = (body, status = 200) => route.fulfill({
      status,
      headers: JSON_HEADERS,
      body: JSON.stringify(body),
    });

    if (pathname === '/api/v1/auth/me') {
      await respond({
        user: {
          userId: '00000000-0000-4000-8000-000000000001',
          username: 'performance@example.test',
          displayName: 'Performance Evidence',
          email: 'performance@example.test',
          initials: 'PE',
          roles: ['ADMIN', 'ROLE_ADMIN'],
          permissions: ['PLATFORM_USE', 'AUDIT_VIEW', 'AUDIT_VIEW_SENSITIVE'],
          authorizationStamp: 'performance-evidence',
          authenticatedAt: '2026-08-24T10:00:00Z',
          mustChangePassword: false,
        },
      });
      return;
    }
    if (pathname === '/api/v1/audit/capabilities') {
      await respond({
        uiEnabled: true,
        view: true,
        viewSensitive: true,
        export: false,
        administer: false,
        instanceScopeOnly: true,
        maxPageSize: RECORD_COUNT,
        maxRangeDays: 31,
      });
      return;
    }
    if (pathname === '/api/v1/audit/event-types') {
      await respond([{
        eventType: 'auth.login.succeeded',
        schemaVersion: 1,
        category: 'SECURITY_ACCESS',
        severity: 'INFO',
        summaryCode: 'audit.auth.login.succeeded',
        dataClassification: 'SENSITIVE',
        retentionClass: 'SECURITY_ACCESS',
      }]);
      return;
    }
    if (pathname === '/api/v1/audit/events' && request.method() === 'GET') {
      await respond({
        items: auditEvents,
        nextCursor: null,
        hasMore: false,
        snapshotAt: '2026-08-24T10:01:00Z',
        sourceHealth: [{ source: 'canonical-audit-store', status: 'CURRENT', lagSeconds: 0 }],
        appliedFilters: {
          from: '2026-08-23T10:01:00Z',
          to: '2026-08-24T10:01:00Z',
          categories: [],
          eventTypes: [],
          outcomes: [],
          severities: [],
          projectId: null,
        },
      });
      return;
    }
    if (pathname.endsWith('/related')) {
      await respond({ items: [] });
      return;
    }
    const detail = pathname.match(/^\/api\/v1\/audit\/events\/([0-9a-f-]+)$/i);
    if (detail && request.method() === 'GET') {
      const selected = auditEvents.find((item) => item.eventId === detail[1]) ?? auditEvents[0];
      await respond({ event: selected, changes: [], metadata: {}, restrictedFieldsOmitted: true });
      return;
    }
    if (pathname === '/api/v1/system/metrics') {
      await respond({
        cpuUsage: 10,
        memory: { usedMb: 512, totalMb: 4096, usagePercent: 12.5 },
        gpu: null,
      });
      return;
    }
    await respond({ code: 'PERFORMANCE_FIXTURE_NOT_REQUIRED' }, 503);
  });
};

const cdpMetric = (metrics, name) => (
  metrics.find((metric) => metric.name === name)?.value ?? 0
);

const runBrowserSample = async (browser, baseUrl) => {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  const page = await context.newPage();
  const pageErrors = [];
  page.on('pageerror', (error) => pageErrors.push(error.message));
  await installApiFixtures(page);
  const cdp = await context.newCDPSession(page);
  await cdp.send('Performance.enable');

  const routeStarted = performance.now();
  await page.goto(`${baseUrl}/design-system`, { waitUntil: 'domcontentloaded' });
  await page.getByRole('heading', { name: 'Дизайн-система', exact: true }).waitFor();
  await page.locator('.page-loading').waitFor({ state: 'detached' });
  await page.waitForLoadState('networkidle');
  const firstRouteRenderMs = performance.now() - routeStarted;
  const performanceMetrics = (await cdp.send('Performance.getMetrics')).metrics;

  const dialogTrigger = page.getByRole('button', { name: 'Открыть диалог', exact: true }).first();
  await dialogTrigger.scrollIntoViewIfNeeded();
  const dialogStarted = performance.now();
  await dialogTrigger.click();
  const dialog = page.locator('[role="dialog"]:visible').first();
  await dialog.waitFor();
  const dialogOpenMs = performance.now() - dialogStarted;
  await dialog.getByRole('button', { name: 'Отмена', exact: true }).click();
  await dialog.waitFor({ state: 'hidden' });

  const drawerTrigger = page.getByRole('button', { name: 'Открыть панель', exact: true }).first();
  await drawerTrigger.scrollIntoViewIfNeeded();
  const drawerStarted = performance.now();
  await drawerTrigger.click();
  const drawer = page.locator('[role="dialog"]:visible').first();
  await drawer.waitFor();
  const drawerOpenMs = performance.now() - drawerStarted;
  await drawer.getByRole('button', { name: 'Закрыть', exact: true }).click();
  await drawer.waitFor({ state: 'hidden' });

  await page.goto(`${baseUrl}/audit`, { waitUntil: 'domcontentloaded' });
  const table = page.locator(`[aria-label="${TABLE_LABEL}"]`).first();
  await table.waitFor({ state: 'visible' });
  await page.waitForLoadState('networkidle');
  const rows = table.getByRole('row');
  const renderedTableRows = Math.max(0, (await rows.count()) - 1);
  const targetRow = rows.last();
  await targetRow.scrollIntoViewIfNeeded();
  const tableStarted = performance.now();
  await targetRow.click();
  await page.locator('[role="dialog"]:visible').first().waitFor();
  const largeTableInteractionMs = performance.now() - tableStarted;

  if (pageErrors.length > 0) {
    throw new Error(`Browser page errors: ${pageErrors.join(' | ')}`);
  }
  await context.close();
  return {
    dialogOpenMs,
    drawerOpenMs,
    firstRouteRenderMs,
    jsHeapUsedMb: cdpMetric(performanceMetrics, 'JSHeapUsedSize') / 1024 / 1024,
    largeTableInteractionMs,
    layoutDurationMs: cdpMetric(performanceMetrics, 'LayoutDuration') * 1_000,
    recalcStyleDurationMs: cdpMetric(performanceMetrics, 'RecalcStyleDuration') * 1_000,
    renderedTableRows,
    scriptDurationMs: cdpMetric(performanceMetrics, 'ScriptDuration') * 1_000,
  };
};

const browserEvidence = async (assetsDirectory, samples) => {
  const server = await startAssetServer(assetsDirectory);
  const browser = await chromium.launch({ headless: true });
  try {
    const results = [];
    for (let sample = 0; sample < samples; sample += 1) {
      results.push(await runBrowserSample(browser, server.baseUrl));
    }
    return summarizeSamples(results);
  } finally {
    await browser.close();
    await server.close();
  }
};

const currentBudgetFailures = (evidence) => {
  const failures = [];
  const checks = [
    ['initial JS raw', evidence.bundle.initialJs.rawBytes, 500_000, 'bytes'],
    ['initial JS gzip', evidence.bundle.initialJs.gzipBytes, 155_000, 'bytes'],
    ['first route render', evidence.browser.firstRouteRenderMs, 5_000, 'ms'],
    ['script duration', evidence.browser.scriptDurationMs, 2_000, 'ms'],
    ['dialog open', evidence.browser.dialogOpenMs, 1_000, 'ms'],
    ['drawer open', evidence.browser.drawerOpenMs, 1_000, 'ms'],
    ['large table interaction', evidence.browser.largeTableInteractionMs, 1_500, 'ms'],
  ];
  for (const [label, actual, limit, unit] of checks) {
    if (actual > limit) failures.push(`${label}: ${round(actual)} ${unit} > ${limit} ${unit}`);
  }
  return failures;
};

const comparisonFailures = (baseline, current) => {
  const failures = [];
  const compare = (label, before, after, multiplier, allowance, unit) => {
    const limit = before * multiplier + allowance;
    if (after > limit) {
      failures.push(`${label}: ${round(after)} ${unit} > regression limit ${round(limit)} ${unit}`);
    }
  };
  compare('initial JS raw', baseline.bundle.initialJs.rawBytes, current.bundle.initialJs.rawBytes, 1, 0, 'bytes');
  compare('initial JS gzip', baseline.bundle.initialJs.gzipBytes, current.bundle.initialJs.gzipBytes, 1, 0, 'bytes');
  compare('first route render', baseline.browser.firstRouteRenderMs, current.browser.firstRouteRenderMs, 1.5, 150, 'ms');
  compare('script duration', baseline.browser.scriptDurationMs, current.browser.scriptDurationMs, 1.5, 50, 'ms');
  compare('dialog open', baseline.browser.dialogOpenMs, current.browser.dialogOpenMs, 1.75, 75, 'ms');
  compare('drawer open', baseline.browser.drawerOpenMs, current.browser.drawerOpenMs, 1.75, 75, 'ms');
  compare('large table interaction', baseline.browser.largeTableInteractionMs, current.browser.largeTableInteractionMs, 1.75, 100, 'ms');
  return failures;
};

const measureBuild = async (label, assetsDirectory, samples) => ({
  label,
  assetsDirectory,
  bundle: bundleEvidence(assetsDirectory),
  browser: await browserEvidence(assetsDirectory, samples),
});

const main = async () => {
  const options = parseArguments(process.argv.slice(2));
  const current = await measureBuild('current', options.currentAssets, options.samples);
  const baseline = options.baselineAssets
    ? await measureBuild('baseline', options.baselineAssets, options.samples)
    : null;
  const report = {
    benchmark: {
      records: RECORD_COUNT,
      samples: options.samples,
      statistic: 'median',
    },
    baseline,
    current,
  };
  console.log(JSON.stringify(report, null, 2));

  const failures = currentBudgetFailures(current);
  if (baseline && options.enforceComparison) {
    failures.push(...comparisonFailures(baseline, current));
  }
  if (failures.length > 0) {
    throw new Error(`UI performance gate failed:\n- ${failures.join('\n- ')}`);
  }
  console.log(`UI performance gate passed: ${basename(options.currentAssets)}, ${options.samples} samples.`);
};

await main();
