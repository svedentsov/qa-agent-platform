const extractIdFromPath = (pattern: RegExp): string | undefined => {
  const match = window.location.pathname.match(pattern);
  return match?.[1];
};

export const useProjectId = (): string | undefined => {
  return extractIdFromPath(/\/test-cases\/projects\/([^\/]+)/);
};

export const useDraftId = (): string | undefined => {
  return extractIdFromPath(/\/test-cases\/drafts\/([^\/]+)/);
};

export const useTestCaseId = (): string | undefined => {
  const pathname = window.location.pathname;
  if (pathname.includes('/projects/') || pathname.includes('/drafts/')) {
    return undefined;
  }
  const match = pathname.match(/\/test-cases\/([^\/]+)/);
  return match?.[1];
};
