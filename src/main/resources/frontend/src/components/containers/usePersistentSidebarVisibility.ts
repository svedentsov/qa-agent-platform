import {
  useCallback,
  useEffect,
  useState,
  type Dispatch,
  type SetStateAction,
} from 'react';

export const SIDEBAR_VISIBILITY_STORAGE_PREFIX = 'qa-agent-platform:sidebar-visibility:';

const resolveStorageKey = (persistenceKey: string) => (
  `${SIDEBAR_VISIBILITY_STORAGE_PREFIX}${persistenceKey}`
);

const readVisibility = (storageKey: string, defaultVisible: boolean): boolean => {
  if (typeof window === 'undefined') {
    return defaultVisible;
  }

  try {
    const storedValue = window.localStorage.getItem(storageKey);
    if (storedValue === 'true') {
      return true;
    }
    if (storedValue === 'false') {
      return false;
    }
  } catch {
    // Storage can be unavailable in private or restricted browser contexts.
  }

  return defaultVisible;
};

const writeVisibility = (storageKey: string, isVisible: boolean): void => {
  if (typeof window === 'undefined') {
    return;
  }

  try {
    window.localStorage.setItem(storageKey, String(isVisible));
  } catch {
    // The in-memory state remains usable when persistence is unavailable.
  }
};

export const usePersistentSidebarVisibility = (
  persistenceKey: string,
  defaultVisible: boolean,
): readonly [boolean, Dispatch<SetStateAction<boolean>>] => {
  const storageKey = resolveStorageKey(persistenceKey);
  const [isVisible, setIsVisibleState] = useState(
    () => readVisibility(storageKey, defaultVisible),
  );

  useEffect(() => {
    setIsVisibleState(readVisibility(storageKey, defaultVisible));
  }, [defaultVisible, storageKey]);

  useEffect(() => {
    const handleStorage = (event: StorageEvent) => {
      if (event.key !== storageKey) {
        return;
      }
      if (event.newValue === 'true') {
        setIsVisibleState(true);
        return;
      }
      if (event.newValue === 'false') {
        setIsVisibleState(false);
        return;
      }
      setIsVisibleState(defaultVisible);
    };

    window.addEventListener('storage', handleStorage);
    return () => window.removeEventListener('storage', handleStorage);
  }, [defaultVisible, storageKey]);

  const setIsVisible = useCallback<Dispatch<SetStateAction<boolean>>>((nextValue) => {
    setIsVisibleState((currentValue) => {
      const resolvedValue = typeof nextValue === 'function'
        ? nextValue(currentValue)
        : nextValue;
      writeVisibility(storageKey, resolvedValue);
      return resolvedValue;
    });
  }, [storageKey]);

  return [isVisible, setIsVisible] as const;
};
