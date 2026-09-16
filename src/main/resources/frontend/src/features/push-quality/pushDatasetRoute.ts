export type PushDatasetRouteMatch =
  | { kind: 'catalog' }
  | { kind: 'dataset'; datasetId: string }
  | { kind: 'item'; datasetId: string; itemId: string };

export type PushDatasetRouteState = {
  query?: string;
  revision?: string;
};

const ROOT = '/ai-agent-testing/push-quality/datasets';

const routeSearch = (
  projectId: string,
  state?: PushDatasetRouteState,
): string => {
  const parameters = [
    projectId ? `projectId=${encodeURIComponent(projectId)}` : '',
    state?.query ? `q=${encodeURIComponent(state.query)}` : '',
    state?.revision ? `revision=${encodeURIComponent(state.revision)}` : '',
  ].filter(Boolean);
  return parameters.length ? `?${parameters.join('&')}` : '';
};

const decoded = (value: string): string | null => {
  try {
    const result = decodeURIComponent(value).trim();
    return result || null;
  } catch {
    return null;
  }
};

export const matchPushDatasetRoute = (
  pathname: string,
): PushDatasetRouteMatch | null => {
  if (pathname === ROOT || pathname === `${ROOT}/`) {
    return { kind: 'catalog' };
  }
  if (pathname === `${ROOT}/golden` || pathname === `${ROOT}/golden/`) return null;

  const itemMatch = pathname.match(
    /^\/ai-agent-testing\/push-quality\/datasets\/([^/]+)\/items\/([^/]+)\/?$/,
  );
  if (itemMatch) {
    const datasetId = decoded(itemMatch[1]);
    const itemId = decoded(itemMatch[2]);
    return datasetId && itemId
      ? { kind: 'item', datasetId, itemId }
      : null;
  }

  const datasetMatch = pathname.match(
    /^\/ai-agent-testing\/push-quality\/datasets\/([^/]+)\/?$/,
  );
  if (datasetMatch) {
    const datasetId = decoded(datasetMatch[1]);
    return datasetId ? { kind: 'dataset', datasetId } : null;
  }

  return null;
};

export const pushDatasetCatalogHref = (
  projectId: string,
  state?: PushDatasetRouteState,
): string => (
  `${ROOT}${routeSearch(projectId, state)}`
);

export const pushDatasetHref = (
  projectId: string,
  datasetId: string,
  state?: PushDatasetRouteState,
): string => (
  `${ROOT}/${encodeURIComponent(datasetId)}${routeSearch(projectId, state)}`
);

export const pushDatasetItemHref = (
  projectId: string,
  datasetId: string,
  itemId: string,
  state?: PushDatasetRouteState,
): string => (
  `${ROOT}/${encodeURIComponent(datasetId)}/items/${encodeURIComponent(itemId)}${
    routeSearch(projectId, state)
  }`
);
