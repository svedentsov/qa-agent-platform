import React, {
  createContext,
  startTransition,
  useCallback,
  useContext,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import { useSessionStore } from '../state/sessionStore';

interface RouterContextType {
  pathname: string;
  search: string;
  sessionId: string | null;
  pendingPathname: string | null;
  pendingSearch: string | null;
  isNavigationPending: boolean;
  navigate: (path: string | null) => void;
  replace: (path: string | null) => void;
}

export type NavigationPreparationRequest = {
  fromPathname: string;
  fromSearch: string;
  replace: boolean;
  target: string;
};

export type NavigationPreparation = (
  request: NavigationPreparationRequest,
) => Promise<void> | void;

const RouterContext = createContext<RouterContextType | null>(null);

const normalizeBasePath = (baseUrl: string) => {
    const trimmed = baseUrl.replace(/^\/+|\/+$/g, '');
    return trimmed ? `/${trimmed}` : '';
};

const DEV_BASE_PATH = import.meta.env.DEV && import.meta.env.MODE !== 'test'
    ? normalizeBasePath(import.meta.env.BASE_URL ?? '/')
    : '';

const toAppPathname = (pathname: string) => {
    const normalizedPathname = pathname === '/' ? '/chat' : pathname;
    if (!DEV_BASE_PATH) {
        return normalizedPathname;
    }
    if (normalizedPathname === DEV_BASE_PATH) {
        return '/chat';
    }
    if (normalizedPathname.startsWith(`${DEV_BASE_PATH}/`)) {
        const stripped = normalizedPathname.slice(DEV_BASE_PATH.length);
        return stripped === '/' ? '/chat' : stripped;
    }
    return normalizedPathname;
};

const toBrowserPath = (fullPath: string) => {
    if (!DEV_BASE_PATH) {
        return fullPath;
    }
    const url = new URL(fullPath, window.location.origin);
    if (url.pathname === DEV_BASE_PATH || url.pathname.startsWith(`${DEV_BASE_PATH}/`)) {
        return `${url.pathname}${url.search}${url.hash}`;
    }
    return `${DEV_BASE_PATH}${url.pathname}${url.search}${url.hash}`;
};

const useLocationState = () => {
    const pendingHistoryCommit = useRef<{
        appPathname: string;
        browserPath: string;
        replace: boolean;
        search: string;
    } | null>(null);
    const [state, setState] = useState(() => {
        const params = new URLSearchParams(window.location.search);
        const pathname = toAppPathname(window.location.pathname);
        return {
            pathname,
            search: window.location.search,
            sessionId: params.get('sessionId')
        };
    });

    useEffect(() => {
        const handlePopState = () => {
            pendingHistoryCommit.current = null;
            const params = new URLSearchParams(window.location.search);
            const pathname = toAppPathname(window.location.pathname);
            setState({
                pathname,
                search: window.location.search,
                sessionId: params.get('sessionId')
            });
        };
        window.addEventListener('popstate', handlePopState);
        return () => window.removeEventListener('popstate', handlePopState);
    }, []);

    useLayoutEffect(() => {
        const commit = pendingHistoryCommit.current;
        if (
            !commit
            || commit.appPathname !== state.pathname
            || commit.search !== state.search
        ) return;
        const historyMethod = commit.replace ? 'replaceState' : 'pushState';
        window.history[historyMethod](
            { pathname: commit.appPathname, search: commit.search },
            '',
            commit.browserPath,
        );
        pendingHistoryCommit.current = null;
    });

    const setLocation = useCallback((fullPath: string, replace = false) => {
        const browserPath = toBrowserPath(fullPath);
        const currentUrl = window.location.pathname + window.location.search + window.location.hash;
        if (browserPath !== currentUrl) {
            const url = new URL(fullPath, window.location.origin);
            const params = new URLSearchParams(url.search);
            const appPathname = toAppPathname(url.pathname);
            pendingHistoryCommit.current = {
                appPathname,
                browserPath,
                replace,
                search: url.search,
            };
            setState({
                pathname: appPathname,
                search: url.search,
                sessionId: params.get('sessionId'),
            });
        }
    }, []);

    return { ...state, setLocation };
};

export const RouterProvider = ({
  children,
  prepareNavigation,
}: {
  children: ReactNode;
  prepareNavigation?: NavigationPreparation;
}) => {
  const setCurrentSessionIdInStore = useSessionStore((state) => state.setCurrentSessionId);
  const { pathname, search, sessionId, setLocation } = useLocationState();
  const [pendingLocation, setPendingLocation] = useState<{
    pathname: string;
    search: string;
  } | null>(null);
  const navigationSequence = useRef(0);
  const pendingBrowserTarget = useRef<string | null>(null);

  useEffect(() => {
    navigationSequence.current += 1;
    pendingBrowserTarget.current = null;
    setPendingLocation(null);
  }, [pathname, search]);

  useEffect(() => {
    setCurrentSessionIdInStore(sessionId);
  }, [sessionId, setCurrentSessionIdInStore]);

  const commitNavigation = useCallback((
    path: string | null,
    shouldReplace: boolean,
  ) => {
    const target = path ?? '/chat';
    const browserTarget = toBrowserPath(target);
    const current = window.location.pathname
      + window.location.search
      + window.location.hash;
    if (browserTarget === current) return;
    if (!prepareNavigation) {
      setLocation(target, shouldReplace);
      return;
    }
    if (pendingBrowserTarget.current === browserTarget) return;

    const targetUrl = new URL(target, window.location.origin);

    const sequence = navigationSequence.current + 1;
    navigationSequence.current = sequence;
    pendingBrowserTarget.current = browserTarget;
    setPendingLocation({
      pathname: toAppPathname(targetUrl.pathname),
      search: targetUrl.search,
    });
    void (async () => {
      try {
        await prepareNavigation({
          fromPathname: pathname,
          fromSearch: search,
          replace: shouldReplace,
          target,
        });
      } catch (error) {
        console.warn('Navigation preparation failed; showing the target error state.', error);
      }
      if (navigationSequence.current !== sequence) return;
      startTransition(() => {
        setLocation(target, shouldReplace);
        pendingBrowserTarget.current = null;
        setPendingLocation(null);
      });
    })();
  }, [pathname, prepareNavigation, search, setLocation]);

  const navigate = useCallback((path: string | null) => {
    commitNavigation(path, false);
  }, [commitNavigation]);

  const replace = useCallback((path: string | null) => {
    commitNavigation(path, true);
  }, [commitNavigation]);

  useEffect(() => {
    const handleInternalPushQualityLink = (event: MouseEvent) => {
      if (
        event.defaultPrevented
        || event.button !== 0
        || event.metaKey
        || event.ctrlKey
        || event.shiftKey
        || event.altKey
        || !(event.target instanceof Element)
      ) return;

      const anchor = event.target.closest<HTMLAnchorElement>('a[href]');
      if (
        !anchor
        || anchor.hasAttribute('download')
        || (anchor.target && anchor.target !== '_self')
      ) return;

      const rawHref = anchor.getAttribute('href');
      if (!rawHref || rawHref.startsWith('#')) return;
      const url = new URL(anchor.href, window.location.origin);
      if (
        url.origin !== window.location.origin
        || !url.pathname.startsWith('/ai-agent-testing/push-quality')
      ) return;

      const currentPath = window.location.pathname
        + window.location.search
        + window.location.hash;
      if (
        url.pathname === window.location.pathname
        && url.search === window.location.search
        && url.hash
      ) return;

      if (!url.search) {
        const currentProjectId = new URLSearchParams(search).get('projectId');
        if (currentProjectId) url.searchParams.set('projectId', currentProjectId);
      }
      const target = `${url.pathname}${url.search}${url.hash}`;
      event.preventDefault();
      if (target !== currentPath) navigate(target);
    };

    document.addEventListener('click', handleInternalPushQualityLink, true);
    return () => {
      document.removeEventListener('click', handleInternalPushQualityLink, true);
    };
  }, [navigate, search]);

  const value = {
    pathname,
    search,
    sessionId,
    pendingPathname: pendingLocation?.pathname ?? null,
    pendingSearch: pendingLocation?.search ?? null,
    isNavigationPending: pendingLocation !== null,
    navigate,
    replace,
  };

  return (
    <RouterContext.Provider value={value}>
      {children}
    </RouterContext.Provider>
  );
};

export const useRouter = (): RouterContextType => {
  const context = useContext(RouterContext);
  if (!context) {
    throw new Error('useRouter must be used within a RouterProvider');
  }
  return context;
};
