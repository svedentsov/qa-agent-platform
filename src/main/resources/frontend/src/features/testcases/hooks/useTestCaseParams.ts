import { useRouter } from '../../../hooks/useRouter';

const extractIdFromPath = (pathname: string, pattern: RegExp): string | undefined => {
  const match = pathname.match(pattern);
  return match?.[1];
};

export const useProjectId = (): string | undefined => {
  const { pathname } = useRouter();
  return extractIdFromPath(pathname, /\/tms\/projects\/([^\/]+)/);
};

export const useDraftId = (): string | undefined => {
  const { pathname } = useRouter();
  return extractIdFromPath(pathname, /\/tms\/drafts\/([^\/]+)/);
};

export const useTestCaseId = (): string | undefined => {
  const { pathname } = useRouter();
  if (pathname.includes('/projects/') || pathname.includes('/drafts/')) {
    return undefined;
  }
  const match = pathname.match(/\/tms\/([^\/]+)/);
  return match?.[1];
};
