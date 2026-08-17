export type PushDatasetRouteMatch =
  | { kind: 'catalog' }
  | { kind: 'dataset'; datasetId: string }
  | { kind: 'item'; datasetId: string; itemId: string };

const ROOT = '/ai-agent-testing/push-quality/datasets';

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

export const pushDatasetCatalogHref = (projectId: string): string => (
  `${ROOT}${projectId ? `?projectId=${encodeURIComponent(projectId)}` : ''}`
);

export const pushDatasetHref = (
  projectId: string,
  datasetId: string,
): string => (
  `${ROOT}/${encodeURIComponent(datasetId)}${
    projectId ? `?projectId=${encodeURIComponent(projectId)}` : ''
  }`
);

export const pushDatasetItemHref = (
  projectId: string,
  datasetId: string,
  itemId: string,
): string => (
  `${ROOT}/${encodeURIComponent(datasetId)}/items/${encodeURIComponent(itemId)}${
    projectId ? `?projectId=${encodeURIComponent(projectId)}` : ''
  }`
);
