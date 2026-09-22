import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { matchPushQualityPreparedRoute } from './pushQualityRoutePreparation';
import { matchPushQualityRunRoute } from './pushQualityRunRoute';

const mainSource = readFileSync(resolve(process.cwd(), 'src/main.tsx'), 'utf8');
const catalogPath = '/ai-agent-testing/push-quality/datasets';
const workspacePath = `${catalogPath}/dataset-1`;

describe('Push Quality dataset navigation contract', () => {
  it('registers the canonical route while keeping it outside legacy run dispatch', () => {
    const datasetRouteEntry =
      `{path: '${catalogPath}', PageComponent: PushDatasetsPage}`;
    const runRouteDispatch = 'const pushRunRoute = matchPushQualityRunRoute(pathname);';

    expect(mainSource).toContain(datasetRouteEntry);
    expect(mainSource.indexOf(datasetRouteEntry))
      .toBeLessThan(mainSource.indexOf(runRouteDispatch));
    expect(matchPushQualityRunRoute(catalogPath)).toBeNull();
    expect(matchPushQualityRunRoute(workspacePath)).toBeNull();
    expect(matchPushQualityPreparedRoute(
      `${workspacePath}?projectId=project-1`,
    )).toEqual({
      kind: 'datasets',
      pathname: workspacePath,
      search: '?projectId=project-1',
    });
  });
});
