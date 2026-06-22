import { useEffect, useRef } from 'react';

export function useCloseOnScroll(isActive: boolean, onClose: () => void) {
  const savedOnClose = useRef(onClose);

  useEffect(() => {
    savedOnClose.current = onClose;
  }, [onClose]);

  useEffect(() => {
    if (!isActive) return;

    const handleScroll = () => {
      savedOnClose.current();
    };

    const options: AddEventListenerOptions = { capture: true, passive: true };

    window.addEventListener('scroll', handleScroll, options);
    document.addEventListener('scroll', handleScroll, options);
    document.addEventListener('wheel', handleScroll, options);
    document.addEventListener('touchmove', handleScroll, options);

    return () => {
      window.removeEventListener('scroll', handleScroll, options);
      document.removeEventListener('scroll', handleScroll, options);
      document.removeEventListener('wheel', handleScroll, options);
      document.removeEventListener('touchmove', handleScroll, options);
    };
  }, [isActive]);
}
