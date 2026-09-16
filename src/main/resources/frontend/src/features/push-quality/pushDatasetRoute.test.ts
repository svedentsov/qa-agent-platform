import { describe, expect, it } from 'vitest';
import {
  matchPushDatasetRoute,
  pushDatasetCatalogHref,
  pushDatasetHref,
  pushDatasetItemHref,
} from './pushDatasetRoute';

describe('pushDatasetRoute', () => {
  it('matches the catalog, dataset workspace, and item detail', () => {
    expect(matchPushDatasetRoute(
      '/ai-agent-testing/push-quality/datasets',
    )).toEqual({ kind: 'catalog' });
    expect(matchPushDatasetRoute(
      '/ai-agent-testing/push-quality/datasets/set%2Fone',
    )).toEqual({ kind: 'dataset', datasetId: 'set/one' });
    expect(matchPushDatasetRoute(
      '/ai-agent-testing/push-quality/datasets/set-1/items/item%2042',
    )).toEqual({
      kind: 'item',
      datasetId: 'set-1',
      itemId: 'item 42',
    });
  });

  it('rejects malformed and unrelated paths', () => {
    expect(matchPushDatasetRoute(
      '/ai-agent-testing/push-quality/datasets/golden',
    )).toBeNull();
    expect(matchPushDatasetRoute(
      '/ai-agent-testing/push-quality/datasets/golden/',
    )).toBeNull();
    expect(matchPushDatasetRoute(
      '/ai-agent-testing/push-quality/datasets/%E0%A4%A',
    )).toBeNull();
    expect(matchPushDatasetRoute(
      '/ai-agent-testing/push-quality/datasets/set-1/unknown',
    )).toBeNull();
    expect(matchPushDatasetRoute('/agentops/datasets')).toBeNull();
  });

  it('builds safe project-scoped links', () => {
    expect(pushDatasetCatalogHref('project 1')).toBe(
      '/ai-agent-testing/push-quality/datasets?projectId=project%201',
    );
    expect(pushDatasetHref('project 1', 'set/1')).toBe(
      '/ai-agent-testing/push-quality/datasets/set%2F1?projectId=project%201',
    );
    expect(pushDatasetItemHref('project 1', 'set/1', 'item 1')).toBe(
      '/ai-agent-testing/push-quality/datasets/set%2F1/items/item%201?projectId=project%201',
    );
    expect(pushDatasetHref('project 1', 'set/1', {
      query: 'TOV_LETTER_YO',
      revision: '17',
    })).toBe(
      '/ai-agent-testing/push-quality/datasets/set%2F1?projectId=project%201&q=TOV_LETTER_YO&revision=17',
    );
  });
});
