import React, { createContext, useContext, useState, useEffect, useCallback, ReactNode } from 'react';
import { useSessionStore } from '../state/sessionStore';

interface RouterContextType {
  pathname: string;
  search: string;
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
            search: window.location.search,
            sessionId: params.get('sessionId')
        };
    });

    useEffect(() => {
        const handlePopState = () => {
            const params = new URLSearchParams(window.location.search);
            const pathname = window.location.pathname === '/' ? '/chat' : window.location.pathname;
            setState({
                pathname,
                search: window.location.search,
                sessionId: params.get('sessionId')
            });
        };
        window.addEventListener('popstate', handlePopState);
        return () => window.removeEventListener('popstate', handlePopState);
    }, []);

    const setLocation = useCallback((fullPath: string) => {
        const currentUrl = window.location.pathname + window.location.search;
        if (fullPath !== currentUrl) {
            const url = new URL(fullPath, window.location.origin);
            const params = new URLSearchParams(url.search);
            window.history.pushState({ pathname: url.pathname, search: url.search }, '', fullPath);
            setState({ 
                pathname: url.pathname, 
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
    if (path === null) {
        setLocation('/chat');
        return;
    }
    setLocation(path);
  }, [setLocation]);

  const value = { pathname, search, sessionId, navigate };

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
