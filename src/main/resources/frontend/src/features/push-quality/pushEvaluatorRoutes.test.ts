import { describe, expect, it } from 'vitest';
import {
  buildPushEvaluatorCatalogHref,
  buildPushEvaluatorDetailHref,
  parsePushEvaluatorCatalogContext,
  parsePushEvaluatorDetailRoute,
} from './pushEvaluatorRoutes';

const urlOf = (href: string) => new URL(href, 'https://example.test');

describe('push evaluator routes', () => {
  it('encodes identity once and opens definition without the catalog peek state', () => {
    const url = urlOf(buildPushEvaluatorDetailHref({
      projectId: 'project & second',
      evaluatorCode: 'CUSTOM/тест?&',
      evaluatorVersionId: 'version/# %',
    }));
    expect(url.pathname).toBe('/ai-agent-testing/push-quality/evaluators/CUSTOM%2F%D1%82%D0%B5%D1%81%D1%82%3F%26');
    expect(url.searchParams.get('projectId')).toBe('project & second');
    expect(url.searchParams.get('evaluatorVersionId')).toBe('version/# %');
    expect(url.searchParams.get('tab')).toBe('definition');
    expect(url.searchParams.has('peek')).toBe(false);
  });

  it('preserves the legacy quality default and validates tabs and panels', () => {
    expect(parsePushEvaluatorDetailRoute('?projectId=P').tab).toBe('quality');
    for (const tab of ['definition', 'comments', 'executions', 'versions', 'quality']) {
      expect(parsePushEvaluatorDetailRoute(`?tab=${tab}`).tab).toBe(tab);
    }
    expect(parsePushEvaluatorDetailRoute('?tab=unknown&panel=payload').tab).toBe('definition');
    expect(parsePushEvaluatorDetailRoute('?tab=&panel=payload').panel).toBe('');
    expect(parsePushEvaluatorDetailRoute('?panel=usages').panel).toBe('usages');
    expect(parsePushEvaluatorDetailRoute('?panel=alerts').panel).toBe('alerts');
    expect(parsePushEvaluatorDetailRoute('?panel=execution-contract').panel).toBe('execution-contract');
    expect(parsePushEvaluatorDetailRoute('?panel=input-mapping').panel).toBe('input-mapping');
    expect(parsePushEvaluatorDetailRoute('?panel=test-run&testRunId=run&testDatasetId=dataset&testRevisionId=revision'))
      .toMatchObject({ panel: 'test-run', testRunId: 'run', testDatasetId: 'dataset', testRevisionId: 'revision' });
  });

  it('round trips mapping identities without allowing a private payload', () => {
    const input = { evaluatorCode: 'CHECK', projectId: 'P', evaluatorVersionId: 'V', panel: 'input-mapping' as const,
      contractProfileId: 'PROFILE', contractProfileVersion: '17', testDatasetId: 'D', testRevisionId: 'R', valuePreview: 'PRIVATE' };
    const href = buildPushEvaluatorDetailHref(input);
    expect(href).not.toContain('PRIVATE');
    expect(parsePushEvaluatorDetailRoute(urlOf(href).search)).toMatchObject({ panel: 'input-mapping', contractProfileId: 'PROFILE',
      contractProfileVersion: '17', testDatasetId: 'D', testRevisionId: 'R' });
  });

  it('round trips an exact version, run, attempt, diff and test selection', () => {
    const state = {
      projectId: 'P', evaluatorVersionId: 'V', baseVersionId: 'B', compareVersionId: 'C',
      runId: 'R', attemptId: 'A', memberId: 'exact:row.member-2', testDatasetId: 'D', testRevisionId: 'REV',
      testRunId: 'TR', testItemId: 'I', executionVersion: 'EV',
      executionStatus: 'FAILED', executionProfileId: 'PR', executionRunId: 'ER',
      executionFrom: '2026-09-01T00:00:00Z', executionTo: '2026-09-06T00:00:00Z',
      contractProfileId: 'EXACT-PROFILE', contractProfileVersion: '17',
      executionType: 'EVALUATOR_TEST', historyRunType: 'EVALUATOR_TEST', historyVersionId: 'HISTORICAL-V', historyItemId: 'ROW',
    };
    const url = urlOf(buildPushEvaluatorDetailHref({
      ...state, evaluatorCode: 'CODE', tab: 'executions', panel: 'alerts',
    }));
    expect(parsePushEvaluatorDetailRoute(url.search)).toMatchObject({
      ...state, tab: 'executions', panel: 'alerts',
    });
  });

  it('restores a typed catalog slice without allowing arbitrary return URLs', () => {
    const catalogContext = {
      query: 'простой & ясный', lifecycle: 'DRAFT', family: 'STYLE',
      sortField: 'updatedAt', sortDesc: true,
    };
    const detailUrl = urlOf(buildPushEvaluatorDetailHref({
      evaluatorCode: 'CODE', catalogContext,
    }));
    const restored = parsePushEvaluatorDetailRoute(detailUrl.search).catalogContext;
    expect(restored).toEqual(catalogContext);
    const catalogUrl = urlOf(buildPushEvaluatorCatalogHref({
      projectId: 'P', evaluatorCode: 'CODE', evaluatorVersionId: 'V',
      catalogContext: restored,
    }));
    expect(parsePushEvaluatorCatalogContext(catalogUrl.search)).toEqual(catalogContext);
    expect(catalogUrl.searchParams.get('peek')).toBe('CODE');
    expect(catalogUrl.searchParams.get('q')).toBe(catalogContext.query);
    expect(catalogUrl.searchParams.has('tab')).toBe(false);
    expect(buildPushEvaluatorCatalogHref({ evaluatorVersionId: 'orphan' }))
      .toBe('/ai-agent-testing/push-quality/evaluators');
    expect(parsePushEvaluatorCatalogContext('?lifecycle=unknown&sort=payload&desc=script'))
      .toEqual({ query: '', lifecycle: '', family: '', sortField: 'label', sortDesc: false });
  });
});
