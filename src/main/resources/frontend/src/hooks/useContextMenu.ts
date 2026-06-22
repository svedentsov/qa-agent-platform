import { useState, useCallback, useEffect, RefObject } from 'react';
import { useClickOutside } from './useClickOutside';
import { useCloseOnScroll } from './useCloseOnScroll';

interface ContextMenuState<T> {
  show: boolean;
  x: number;
  y: number;
  item: T | null;
}

export function useContextMenu<T>(menuRef: RefObject<HTMLDivElement>) {
  const [menuState, setMenuState] = useState<ContextMenuState<T>>({ show: false, x: 0, y: 0, item: null });

  const openMenu = useCallback((event: React.MouseEvent, item: T) => {
    setMenuState({ show: true, x: event.clientX, y: event.clientY, item });
  }, []);

  const closeMenu = useCallback(() => {
    setMenuState(prev => ({ ...prev, show: false }));
  }, []);

  useClickOutside(menuRef, closeMenu);
  useCloseOnScroll(menuState.show, closeMenu);

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        closeMenu();
      }
    };
    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [closeMenu]);

  return { menuState, openMenu, closeMenu };
}
