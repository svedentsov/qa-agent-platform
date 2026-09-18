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
  registerNavigationBlocker: (blocker: NavigationBlocker) => () => void;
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

export type NavigationBlocker = (
  request: NavigationPreparationRequest,
) => Promise<boolean> | boolean;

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

const readBrowserLocation = () => {
    const params = new URLSearchParams(window.location.search);
    return {
        pathname: toAppPathname(window.location.pathname),
        search: window.location.search,
        sessionId: params.get('sessionId'),
    };
};

const useLocationState = () => {
    const pendingHistoryCommit = useRef<{
        appPathname: string;
        browserPath: string;
        replace: boolean;
        search: string;
    } | null>(null);
    const [state, setState] = useState(readBrowserLocation);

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

    const syncFromBrowser = useCallback(() => {
        pendingHistoryCommit.current = null;
        setState(readBrowserLocation());
    }, []);

    return { ...state, setLocation, syncFromBrowser };
};

const PUSH_QUALITY_ROOT = '/ai-agent-testing/push-quality';
const MAX_PREPARED_NAVIGATIONS = 32;
const PREPARED_NAVIGATION_TTL_MS = 5 * 60_000;
const PUSH_QUALITY_SECTION_LINK_SELECTOR =
  '[data-push-quality-navigation-row="true"] a[role="tab"][href]';

const pushQualityAnchorTarget = (
  anchor: HTMLAnchorElement,
  currentSearch: string,
): string | null => {
  if (
    anchor.hasAttribute('download')
    || anchor.hasAttribute('data-push-quality-local-selection')
    || (anchor.target && anchor.target !== '_self')
  ) return null;

  const rawHref = anchor.getAttribute('href');
  if (!rawHref || rawHref.startsWith('#')) return null;
  const url = new URL(anchor.href, window.location.origin);
  if (
    url.origin !== window.location.origin
    || !url.pathname.startsWith(PUSH_QUALITY_ROOT)
  ) return null;

  if (!url.searchParams.has('projectId')) {
    const currentProjectId = new URLSearchParams(currentSearch).get('projectId');
    if (currentProjectId) url.searchParams.set('projectId', currentProjectId);
  }
  return `${url.pathname}${url.search}${url.hash}`;
};

export const RouterProvider = ({
  children,
  prepareNavigation,
}: {
  children: ReactNode;
  prepareNavigation?: NavigationPreparation;
}) => {
  const setCurrentSessionIdInStore = useSessionStore((state) => state.setCurrentSessionId);
  const {
    pathname,
    search,
    sessionId,
    setLocation,
    syncFromBrowser,
  } = useLocationState();
  const [pendingLocation, setPendingLocation] = useState<{
    pathname: string;
    search: string;
  } | null>(null);
  const navigationSequence = useRef(0);
  const pendingBrowserTarget = useRef<string | null>(null);
  const preparationCache = useRef(new Map<string, Promise<void>>());
  const navigationBlockers = useRef(new Set<NavigationBlocker>());

  const registerNavigationBlocker = useCallback((blocker: NavigationBlocker) => {
    navigationBlockers.current.add(blocker);
    return () => {
      navigationBlockers.current.delete(blocker);
    };
  }, []);

  const navigationAllowed = useCallback(async (
    request: NavigationPreparationRequest,
  ): Promise<boolean> => {
    for (const blocker of Array.from(navigationBlockers.current)) {
      if (!await blocker(request)) return false;
    }
    return true;
  }, []);

  useEffect(() => {
    navigationSequence.current += 1;
    pendingBrowserTarget.current = null;
    setPendingLocation(null);
  }, [pathname, search]);

  useEffect(() => {
    setCurrentSessionIdInStore(sessionId);
  }, [sessionId, setCurrentSessionIdInStore]);

  const prepareTarget = useCallback((
    target: string,
    shouldReplace: boolean,
  ): Promise<void> => {
    if (!prepareNavigation) return Promise.resolve();
    const browserTarget = toBrowserPath(target);
    const cached = preparationCache.current.get(browserTarget);
    if (cached) return cached;

    let preparation: Promise<void>;
    try {
      preparation = Promise.resolve(prepareNavigation({
        fromPathname: pathname,
        fromSearch: search,
        replace: shouldReplace,
        target,
      })).then(() => undefined);
    } catch (error) {
      preparation = Promise.reject(error);
    }
    preparationCache.current.set(browserTarget, preparation);
    void preparation.then(() => {
      window.setTimeout(() => {
        if (preparationCache.current.get(browserTarget) === preparation) {
          preparationCache.current.delete(browserTarget);
        }
      }, PREPARED_NAVIGATION_TTL_MS);
    }).catch(() => {
      if (preparationCache.current.get(browserTarget) === preparation) {
        preparationCache.current.delete(browserTarget);
      }
    });
    if (preparationCache.current.size > MAX_PREPARED_NAVIGATIONS) {
      const oldest = preparationCache.current.keys().next().value;
      if (oldest) preparationCache.current.delete(oldest);
    }
    return preparation;
  }, [pathname, prepareNavigation, search]);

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
    const startNavigation = () => {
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
          await prepareTarget(target, shouldReplace);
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
    };

    if (navigationBlockers.current.size === 0) {
      startNavigation();
      return;
    }
    if (pendingBrowserTarget.current === browserTarget) return;

    const sequence = navigationSequence.current + 1;
    navigationSequence.current = sequence;
    pendingBrowserTarget.current = browserTarget;
    void (async () => {
      let allowed = false;
      try {
        allowed = await navigationAllowed({
          fromPathname: pathname,
          fromSearch: search,
          replace: shouldReplace,
          target,
        });
      } catch (error) {
        console.warn('Navigation blocker failed; keeping the current page visible.', error);
      }
      if (navigationSequence.current !== sequence) return;
      pendingBrowserTarget.current = null;
      if (allowed) startNavigation();
    })();
  }, [navigationAllowed, pathname, prepareNavigation, prepareTarget, search, setLocation]);

  const navigate = useCallback((path: string | null) => {
    commitNavigation(path, false);
  }, [commitNavigation]);

  const replace = useCallback((path: string | null) => {
    commitNavigation(path, true);
  }, [commitNavigation]);

  useEffect(() => {
    const handlePopState = () => {
      const target = `${toAppPathname(window.location.pathname)}`
        + window.location.search
        + window.location.hash;
      const targetUrl = new URL(target, window.location.origin);
      if (
        toAppPathname(targetUrl.pathname) === pathname
        && targetUrl.search === search
      ) {
        pendingBrowserTarget.current = null;
        setPendingLocation(null);
        return;
      }

      const browserTarget = window.location.pathname
        + window.location.search
        + window.location.hash;
      const completeHistoryNavigation = () => {
        const sequence = navigationSequence.current + 1;
        navigationSequence.current = sequence;
        pendingBrowserTarget.current = browserTarget;
        setPendingLocation({
          pathname: toAppPathname(targetUrl.pathname),
          search: targetUrl.search,
        });
        void (async () => {
          try {
            await prepareTarget(target, true);
          } catch (error) {
            console.warn('History navigation preparation failed; showing the target error state.', error);
          }
          if (navigationSequence.current !== sequence) return;
          startTransition(() => {
            syncFromBrowser();
            pendingBrowserTarget.current = null;
            setPendingLocation(null);
          });
        })();
      };

      if (navigationBlockers.current.size === 0) {
        completeHistoryNavigation();
        return;
      }

      const sequence = navigationSequence.current + 1;
      navigationSequence.current = sequence;
      pendingBrowserTarget.current = browserTarget;
      void (async () => {
        let allowed = false;
        try {
          allowed = await navigationAllowed({
            fromPathname: pathname,
            fromSearch: search,
            replace: true,
            target,
          });
        } catch (error) {
          console.warn('History navigation blocker failed; restoring the current page.', error);
        }
        if (navigationSequence.current !== sequence) return;
        pendingBrowserTarget.current = null;
        if (allowed) {
          completeHistoryNavigation();
          return;
        }
        window.history.replaceState(
          window.history.state,
          '',
          toBrowserPath(`${pathname}${search}`),
        );
        setPendingLocation(null);
      })();
    };

    window.addEventListener('popstate', handlePopState);
    return () => window.removeEventListener('popstate', handlePopState);
  }, [navigationAllowed, pathname, prepareTarget, search, syncFromBrowser]);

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
      if (!anchor) return;
      const target = pushQualityAnchorTarget(anchor, search);
      if (!target) return;
      const url = new URL(target, window.location.origin);

      const currentPath = window.location.pathname
        + window.location.search
        + window.location.hash;
      if (
        url.pathname === window.location.pathname
        && url.search === window.location.search
        && url.hash
      ) return;

      event.preventDefault();
      if (target !== currentPath) navigate(target);
    };

    document.addEventListener('click', handleInternalPushQualityLink, true);
    return () => {
      document.removeEventListener('click', handleInternalPushQualityLink, true);
    };
  }, [navigate, search]);

  useEffect(() => {
    const handlePushQualityNavigationIntent = (event: Event) => {
      if (!(event.target instanceof Element)) return;
      const anchor = event.target.closest<HTMLAnchorElement>('a[href]');
      if (!anchor) return;
      const target = pushQualityAnchorTarget(anchor, search);
      if (!target) return;
      const currentPath = window.location.pathname
        + window.location.search
        + window.location.hash;
      if (toBrowserPath(target) === currentPath) return;
      void prepareTarget(target, false).catch(() => undefined);
    };

    document.addEventListener('pointerover', handlePushQualityNavigationIntent, true);
    document.addEventListener('focusin', handlePushQualityNavigationIntent, true);
    return () => {
      document.removeEventListener('pointerover', handlePushQualityNavigationIntent, true);
      document.removeEventListener('focusin', handlePushQualityNavigationIntent, true);
    };
  }, [prepareTarget, search]);

  useEffect(() => {
    if (
      !prepareNavigation
      || !pathname.startsWith(PUSH_QUALITY_ROOT)
    ) return;

    const prewarmSectionRoutes = () => {
      const currentPath = window.location.pathname
        + window.location.search
        + window.location.hash;
      const targets = new Set(
        Array.from(document.querySelectorAll<HTMLAnchorElement>(
          PUSH_QUALITY_SECTION_LINK_SELECTOR,
        ))
          .map(anchor => pushQualityAnchorTarget(anchor, search))
          .filter((target): target is string => (
            target !== null && toBrowserPath(target) !== currentPath
          )),
      );

      targets.forEach((target) => {
        void prepareTarget(target, false).catch(() => undefined);
      });
    };

    const timeoutId = window.setTimeout(prewarmSectionRoutes, 0);
    return () => window.clearTimeout(timeoutId);
  }, [pathname, prepareNavigation, prepareTarget, search]);

  const value = {
    pathname,
    search,
    sessionId,
    pendingPathname: pendingLocation?.pathname ?? null,
    pendingSearch: pendingLocation?.search ?? null,
    isNavigationPending: pendingLocation !== null,
    navigate,
    replace,
    registerNavigationBlocker,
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

export const useNavigationBlocker = (
  blocker: NavigationBlocker,
  enabled = true,
): void => {
  const { registerNavigationBlocker } = useRouter();
  const blockerRef = useRef(blocker);
  blockerRef.current = blocker;

  useEffect(() => {
    if (!enabled) return undefined;
    return registerNavigationBlocker(request => blockerRef.current(request));
  }, [enabled, registerNavigationBlocker]);
};
