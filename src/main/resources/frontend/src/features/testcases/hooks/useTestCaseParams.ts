const extractIdFromPath = (pattern: RegExp): string | undefined => {
  const match = window.location.pathname.match(pattern);
  return match?.[1];
};

export const useProjectId = (): string | undefined => {
  return extractIdFromPath(/\/tms\/projects\/([^\/]+)/);
};

export const useDraftId = (): string | undefined => {
  return extractIdFromPath(/\/tms\/drafts\/([^\/]+)/);
};

export const useTestCaseId = (): string | undefined => {
  const pathname = window.location.pathname;
  if (pathname.includes('/projects/') || pathname.includes('/drafts/')) {
    return undefined;
  }
  const match = pathname.match(/\/tms\/([^\/]+)/);
  return match?.[1];
};
