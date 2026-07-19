import React, { createContext, useContext, useState, useEffect, useCallback, ReactNode } from 'react';
import { useSessionStore } from '../state/sessionStore';

interface RouterContextType {
  pathname: string;
  search: string;
  sessionId: string | null;
  navigate: (path: string | null) => void;
  replace: (path: string | null) => void;
}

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

    const setLocation = useCallback((fullPath: string, replace = false) => {
        const browserPath = toBrowserPath(fullPath);
        const currentUrl = window.location.pathname + window.location.search + window.location.hash;
        if (browserPath !== currentUrl) {
            const url = new URL(fullPath, window.location.origin);
            const params = new URLSearchParams(url.search);
            const appPathname = toAppPathname(url.pathname);
            const historyMethod = replace ? 'replaceState' : 'pushState';
            window.history[historyMethod]({ pathname: appPathname, search: url.search }, '', browserPath);
            setState({ 
                pathname: appPathname, 
                search: url.search, 
                sessionId: params.get('sessionId') 
            });
        }
    }, []);

    return { ...state, setLocation };
};

export const RouterProvider = ({ children }: { children: ReactNode }) => {
  const setCurrentSessionIdInStore = useSessionStore((state) => state.setCurrentSessionId);
  const { pathname, search, sessionId, setLocation } = useLocationState();

  useEffect(() => {
    setCurrentSessionIdInStore(sessionId);
  }, [sessionId, setCurrentSessionIdInStore]);

  const navigate = useCallback((path: string | null) => {
    setLocation(path ?? '/chat');
  }, [setLocation]);

  const replace = useCallback((path: string | null) => {
    setLocation(path ?? '/chat', true);
  }, [setLocation]);

  const value = { pathname, search, sessionId, navigate, replace };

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
