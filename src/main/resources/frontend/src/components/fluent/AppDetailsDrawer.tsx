import { useEffect, useRef, type ReactNode } from 'react';
import {
  Button,
  DrawerBody,
  DrawerFooter,
  DrawerHeader,
  DrawerHeaderTitle,
  OverlayDrawer,
} from '@fluentui/react-components';
import { Dismiss24Regular } from '@fluentui/react-icons';
import styles from './AppFluent.module.css';

interface AppDetailsDrawerProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: ReactNode;
  children: ReactNode;
  actions?: ReactNode;
  position?: 'start' | 'end';
  size?: 'small' | 'medium' | 'large' | 'full';
  closeLabel?: string;
  ariaLabel?: string;
}

export const AppDetailsDrawer = ({
  open,
  onOpenChange,
  title,
  children,
  actions,
  position = 'end',
  size = 'medium',
  closeLabel = 'Закрыть панель',
  ariaLabel,
}: AppDetailsDrawerProps) => {
  const closeButtonRef = useRef<HTMLButtonElement>(null);
  const previouslyFocusedRef = useRef<HTMLElement | null>(null);
  const wasOpenRef = useRef(false);

  if (open && !wasOpenRef.current) {
    const activeElement = document.activeElement instanceof HTMLElement
      ? document.activeElement
      : null;
    previouslyFocusedRef.current = activeElement?.closest('.fluent-migration-scope')
      ? activeElement
      : null;
  }
  wasOpenRef.current = open;

  useEffect(() => {
    if (!open) return undefined;
    const timer = window.setTimeout(() => closeButtonRef.current?.focus(), 0);
    return () => {
      window.clearTimeout(timer);
      const focusTarget = previouslyFocusedRef.current;
      previouslyFocusedRef.current = null;
      window.setTimeout(() => {
        if (focusTarget?.isConnected) focusTarget.focus({ preventScroll: true });
      }, 0);
    };
  }, [open]);

  return (
    <OverlayDrawer
      open={open}
      unmountOnClose
      position={position}
      size={size}
      aria-label={ariaLabel ?? (typeof title === 'string' ? title : undefined)}
      onOpenChange={(_, data) => onOpenChange(data.open)}
    >
      <DrawerHeader>
        <DrawerHeaderTitle
          action={(
            <Button
              ref={closeButtonRef}
              appearance="subtle"
              icon={<Dismiss24Regular />}
              aria-label={closeLabel}
              onClick={() => onOpenChange(false)}
            />
          )}
        >
          {title}
        </DrawerHeaderTitle>
      </DrawerHeader>
      <DrawerBody className={styles.drawerBody}>{children}</DrawerBody>
      {actions && <DrawerFooter className={styles.drawerActions}>{actions}</DrawerFooter>}
    </OverlayDrawer>
  );
};
