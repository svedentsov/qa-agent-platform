const PUSH_QUALITY_SECTION_ROOT = '/ai-agent-testing/push-quality';

const isPushQualitySectionPath = (pathname: string): boolean => (
  pathname === PUSH_QUALITY_SECTION_ROOT
  || pathname.startsWith(`${PUSH_QUALITY_SECTION_ROOT}/`)
);

export const getPageBoundaryKey = (
  pathname: string,
  search: string,
  sectionScoped: boolean,
): string => {
  if (isPushQualitySectionPath(pathname)) {
    return PUSH_QUALITY_SECTION_ROOT;
  }
  return sectionScoped ? pathname : `${pathname}${search}`;
};
