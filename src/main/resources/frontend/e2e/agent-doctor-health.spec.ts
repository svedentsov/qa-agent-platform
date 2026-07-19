import { expect, test } from '@playwright/test';
import type { Page, TestInfo } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const jsonHeaders = {
  'content-type': 'application/json; charset=utf-8',
};

const scan = {
  id: 'scan-1',
  agentId: 'test-case-generator',
  runtimeMode: 'agent-default',
  projectId: 'qa-agent-platform',
  windowStart: '2026-07-03T05:00:00Z',
  windowEnd: '2026-07-03T06:00:00Z',
  score: {
    reliability: 0.66,
    efficiency: 0.58,
    policyCompliance: 0.91,
    toolEffectiveness: 0.72,
    memoryQuality: 0.64,
    skillQuality: 0.8,
    evidenceQuality: 0.52,
    recoveryAbility: 0.61,
    overall: 0.68,
    reasons: ['tool loop threshold exceeded'],
  },
  signalCount: 2,
  symptomCount: 2,
  diagnosisCount: 1,
  criticalCount: 1,
  createdAt: '2026-07-03T06:01:00Z',
};

const baseRepair = {
  id: 'repair-1',
  diagnosisId: 'diagnosis-1',
  status: 'PROPOSED',
  actionType: 'PROMPT_PATCH',
  riskLevel: 'LOW',
  title: 'Limit retry loop',
  description: 'Add loop guard and force evidence citation before another tool call.',
  parameters: { maxRepeats: 2 },
  expectedEffects: ['lower tool loop count'],
  verificationSteps: ['run another health scan'],
  requiresApproval: true,
  reviewedBy: null,
  reviewReason: null,
  reviewedAt: null,
  appliedAt: null,
  createdAt: '2026-07-03T06:02:00Z',
};

function buildDiagnosis(repairStatus: string, diagnosisStatus = 'OPEN') {
  return {
    id: 'diagnosis-1',
    scanId: 'scan-1',
    status: diagnosisStatus,
    category: 'TOOL_ORCHESTRATION',
    severity: 'CRITICAL',
    title: 'Tool loop diagnosis',
    explanation: 'Agent repeated the same tool without enough new evidence.',
    symptoms: [{ type: 'TOOL_LOOP', count: 5 }],
    probableCauses: ['planner retry budget is too loose'],
    evidence: [{ trajectoryId: 'trajectory-1', tool: 'search' }],
    repairProposals: [{
      ...baseRepair,
      status: repairStatus,
      reviewedBy: repairStatus === 'PROPOSED' ? null : 'ui-reviewer',
      reviewReason: repairStatus === 'PROPOSED' ? null : 'reviewed in doctor UI',
    }],
    confidence: 0.83,
    createdAt: '2026-07-03T06:03:00Z',
    updatedAt: '2026-07-03T06:04:00Z',
  };
}

async function installDoctorMocks(page: Page, counters: { run: number; approve: number; apply: number; verify: number }) {
  let repairStatus = 'PROPOSED';
  let diagnosisStatus = 'OPEN';

  await page.route('**/api/v1/**', async (route) => {
    const url = new URL(route.request().url());
    if (url.pathname === '/api/v1/system/metrics') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          cpuUsage: 24.2,
          memory: { usedMb: 4096, totalMb: 16384, usagePercent: 25 },
          gpu: null,
        }),
      });
      return;
    }
    await route.fulfill({ status: 200, headers: jsonHeaders, body: route.request().method() === 'GET' ? '[]' : '{}' });
  });

  await page.route('**/api/v1/agent-doctor/**', async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.replace('/api/v1/agent-doctor', '');
    const diagnosis = buildDiagnosis(repairStatus, diagnosisStatus);

    if (path === '/diagnostics') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          enabled: true,
          scheduledScansEnabled: false,
          repairProposalsEnabled: true,
          autoVerifyEnabled: false,
          totalScans: 1,
          totalDiagnoses: 1,
          diagnosesByStatus: { [diagnosisStatus]: 1 },
          diagnosesBySeverity: { CRITICAL: 1 },
          repairsByStatus: { [repairStatus]: 1 },
          lastScan: scan,
          checkedAt: '2026-07-03T06:05:00Z',
        }),
      });
      return;
    }
    if (path === '/scans' && route.request().method() === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([scan]) });
      return;
    }
    if (path === '/scans/scan-1') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          scan,
          signals: [{
            id: 'signal-1',
            scanId: 'scan-1',
            agentId: 'test-case-generator',
            runtimeMode: 'agent-default',
            type: 'TOOL_LOOP',
            severity: 'CRITICAL',
            title: 'Repeated search tool',
            summary: 'The same search action repeated five times.',
            measurements: { repeats: 5 },
            evidence: [{ trajectoryId: 'trajectory-1' }],
            observedAt: '2026-07-03T06:00:00Z',
          }],
          diagnoses: [diagnosis],
        }),
      });
      return;
    }
    if (path === '/diagnoses' && route.request().method() === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify([diagnosis]) });
      return;
    }
    if (path === '/diagnoses/diagnosis-1' && route.request().method() === 'GET') {
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(diagnosis) });
      return;
    }
    if (path === '/scans/run') {
      counters.run += 1;
      await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify(scan) });
      return;
    }
    if (path === '/repairs/repair-1/review') {
      counters.approve += 1;
      repairStatus = 'APPROVED';
      diagnosisStatus = 'REPAIR_APPROVED';
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({ ...baseRepair, status: repairStatus, reviewedBy: 'ui-reviewer' }),
      });
      return;
    }
    if (path === '/repairs/repair-1/apply') {
      counters.apply += 1;
      repairStatus = 'APPLIED';
      diagnosisStatus = 'REPAIR_APPLIED';
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({ ...baseRepair, status: repairStatus, reviewedBy: 'ui-reviewer' }),
      });
      return;
    }
    if (path === '/diagnoses/diagnosis-1/verify') {
      counters.verify += 1;
      diagnosisStatus = 'RESOLVED';
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify({
          diagnosisId: 'diagnosis-1',
          status: diagnosisStatus,
          scoreOverall: 0.9,
          baselineScanId: 'scan-1',
          verificationScanId: 'scan-verified-1',
          baselineScoreOverall: 0.68,
          verificationScoreOverall: 0.9,
          baselineSymptomCount: 2,
          verificationSymptomCount: 0,
          verifiedAt: '2026-07-03T06:10:00Z',
        }),
      });
      return;
    }
    await route.fulfill({ status: 200, headers: jsonHeaders, body: JSON.stringify({}) });
  });
  await installAuthenticatedSessionMock(page);
}

test.describe('Agent Doctor Health UI', () => {
  test('desktop page runs scan and completes repair review flow', async ({ page }, testInfo) => {
    const diagnosticsLog = collectBrowserDiagnostics(page);
    const counters = { run: 0, approve: 0, apply: 0, verify: 0 };
    await installDoctorMocks(page, counters);
    await page.goto('/agent-doctor-health');

    try {
      await expect(page.getByRole('heading', { name: 'Здоровье агентов' })).toBeVisible();
      await expect(page.getByText('Tool loop diagnosis').first()).toBeVisible();
      await expect(page.getByText('Repeated search tool')).toBeVisible();
      await expect(page.getByText('Limit retry loop')).toBeVisible();

      await page.getByRole('button', { name: 'Запустить скан' }).click();
      await expect.poll(() => counters.run).toBe(1);

      await page.getByRole('button', { name: 'Одобрить' }).click();
      await page.getByLabel('Причина: одобрения ремонта').fill('проверено в интерфейсе здоровья');
      await page.getByRole('button', { name: 'Одобрить ремонт' }).click();
      await expect.poll(() => counters.approve).toBe(1);
      await expect(
        page
          .getByRole('button', { name: 'Открыть диагноз Tool loop diagnosis' })
          .filter({ hasText: 'Ремонт одобрен' }),
      ).toBeVisible();

      await expect(page.getByRole('button', { name: 'Применить' })).toBeEnabled();
      await page.getByRole('button', { name: 'Применить' }).click();
      await page.getByLabel('Причина: применения ремонта').fill('можно записать применение');
      await page.getByRole('button', { name: 'Применить ремонт' }).click();
      await expect.poll(() => counters.apply).toBe(1);

      await page.getByRole('button', { name: 'Проверить' }).click();
      await page.getByLabel('Причина: проверки диагноза').fill('проверено после ремонта');
      await page.getByRole('button', { name: 'Проверить диагноз' }).click();
      await expect.poll(() => counters.verify).toBe(1);
      await expect(page.getByText('Результат проверки')).toBeVisible();
      await expect(page.getByText('Проверочный скан scan-verified-1')).toBeVisible();
    } catch (error) {
      await attachBrowserDiagnostics(page, testInfo, diagnosticsLog.messages);
      throw error;
    } finally {
      diagnosticsLog.dispose();
    }
  });

  test('mobile page keeps doctor controls reachable without horizontal overflow', async ({ page }, testInfo) => {
    const diagnosticsLog = collectBrowserDiagnostics(page);
    const counters = { run: 0, approve: 0, apply: 0, verify: 0 };
    await installDoctorMocks(page, counters);
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/agent-doctor-health');

    try {
      await expect(page.getByText('Tool loop diagnosis').first()).toBeVisible();
      await expect(page.getByRole('button', { name: 'Запустить скан' })).toBeVisible();
      await expect(page.getByRole('button', { name: 'Одобрить' })).toBeVisible();
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow).toBeLessThanOrEqual(1);
    } catch (error) {
      await attachBrowserDiagnostics(page, testInfo, diagnosticsLog.messages);
      throw error;
    } finally {
      diagnosticsLog.dispose();
    }
  });
});

function collectBrowserDiagnostics(page: Page) {
  const messages: string[] = [];
  const onConsole = (message: Parameters<Page['on']>[1]) => {
    if (['error', 'warning'].includes(message.type())) {
      messages.push(`[console:${message.type()}] ${message.text()}`);
    }
  };
  const onPageError = (error: Error) => {
    messages.push(`[pageerror] ${error.message}`);
  };
  const onRequestFailed = (request: Parameters<Page['on']>[1]) => {
    messages.push(`[requestfailed] ${request.method()} ${request.url()} ${request.failure()?.errorText ?? ''}`);
  };
  page.on('console', onConsole);
  page.on('pageerror', onPageError);
  page.on('requestfailed', onRequestFailed);
  return {
    messages,
    dispose: () => {
      page.off('console', onConsole);
      page.off('pageerror', onPageError);
      page.off('requestfailed', onRequestFailed);
    },
  };
}

async function attachBrowserDiagnostics(page: Page, testInfo: TestInfo, messages: string[]) {
  await testInfo.attach('browser-diagnostics', {
    body: messages.join('\n') || 'no browser diagnostics captured',
    contentType: 'text/plain',
  });
  await testInfo.attach('page-html', {
    body: await page.content(),
    contentType: 'text/html',
  });
}
