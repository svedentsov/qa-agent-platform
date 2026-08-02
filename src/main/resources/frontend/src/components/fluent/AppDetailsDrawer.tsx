import { useEffect, useRef, type ReactNode } from 'react';
import {
  Button,
  DrawerBody,
  DrawerFooter,
  DrawerHeader,
  DrawerHeaderTitle,
  InlineDrawer,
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
  modalType?: 'modal' | 'non-modal' | 'alert';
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
  modalType = 'modal',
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

  useEffect(() => {
    if (!open || modalType !== 'non-modal') return undefined;
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !event.defaultPrevented) onOpenChange(false);
    };
    document.addEventListener('keydown', closeOnEscape);
    return () => document.removeEventListener('keydown', closeOnEscape);
  }, [modalType, onOpenChange, open]);

  const content = (
    <>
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
    </>
  );

  if (modalType === 'non-modal') {
    return (
      <InlineDrawer
        open={open}
        unmountOnClose
        position={position}
        size={size}
        role="dialog"
        aria-label={ariaLabel ?? (typeof title === 'string' ? title : undefined)}
        className={styles.nonModalDrawer}
      >
        {content}
      </InlineDrawer>
    );
  }

  return (
    <OverlayDrawer
      open={open}
      unmountOnClose
      position={position}
      size={size}
      modalType={modalType}
      aria-label={ariaLabel ?? (typeof title === 'string' ? title : undefined)}
      onOpenChange={(_, data) => onOpenChange(data.open)}
    >
      {content}
    </OverlayDrawer>
  );
};
