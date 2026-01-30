import React, { createContext, useContext, useState, useEffect, useCallback, ReactNode } from 'react';
import { useSessionStore } from '../state/sessionStore';

interface RouterContextType {
  pathname: string;
  sessionId: string | null;
  navigate: (path: string | null) => void;
}

const RouterContext = createContext<RouterContextType | null>(null);

const useLocationState = () => {
    const [state, setState] = useState(() => {
        const params = new URLSearchParams(window.location.search);
        const pathname = window.location.pathname === '/' ? '/chat' : window.location.pathname;
        return {
            pathname,
            sessionId: params.get('sessionId')
        };
    });

    useEffect(() => {
        const handlePopState = () => {
            const params = new URLSearchParams(window.location.search);
            const pathname = window.location.pathname === '/' ? '/chat' : window.location.pathname;
            setState({
                pathname,
                sessionId: params.get('sessionId')
            });
        };
        window.addEventListener('popstate', handlePopState);
        return () => window.removeEventListener('popstate', handlePopState);
    }, []);

    const setLocation = useCallback((pathname: string, sessionId: string | null) => {
        const newUrl = sessionId ? `${pathname}?sessionId=${sessionId}` : pathname;
        const currentUrl = window.location.pathname + window.location.search;
        if (newUrl !== currentUrl) {
            window.history.pushState({ pathname, sessionId }, '', newUrl);
            setState({ pathname, sessionId });
        }
    }, []);

    return { ...state, setLocation };
};

export const RouterProvider = ({ children }: { children: ReactNode }) => {
  const setCurrentSessionIdInStore = useSessionStore((state) => state.setCurrentSessionId);
  const { pathname, sessionId, setLocation } = useLocationState();

  useEffect(() => {
    setCurrentSessionIdInStore(sessionId);
  }, [sessionId, setCurrentSessionIdInStore]);

  const navigate = useCallback((path: string | null) => {
    if (path === null) {
        setLocation('/chat', null);
        return;
    }
    const url = new URL(path, window.location.origin);
    const newSessionId = url.searchParams.get('sessionId');
    setLocation(url.pathname, newSessionId);
  }, [setLocation]);

  const value = { pathname, sessionId, navigate };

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
