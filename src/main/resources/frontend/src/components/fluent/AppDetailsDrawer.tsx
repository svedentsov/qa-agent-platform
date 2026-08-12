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
  headerActions?: ReactNode;
  headerClassName?: string;
  footerClassName?: string;
  drawerClassName?: string;
  expanded?: boolean;
  variant?: 'default' | 'peek';
  restoreFocusTarget?: () => HTMLElement | null;
  suppressRestoreFocusRingOnEscape?: boolean;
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
  headerActions,
  headerClassName,
  footerClassName,
  drawerClassName,
  expanded = false,
  variant = 'default',
  restoreFocusTarget,
  suppressRestoreFocusRingOnEscape = false,
}: AppDetailsDrawerProps) => {
  const closeButtonRef = useRef<HTMLButtonElement>(null);
  const previouslyFocusedRef = useRef<HTMLElement | null>(null);
  const restoreFocusTargetRef = useRef(restoreFocusTarget);
  const wasOpenRef = useRef(false);
  const closedByEscapeRef = useRef(false);

  restoreFocusTargetRef.current = restoreFocusTarget;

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
      const focusTarget = restoreFocusTargetRef.current?.()
        ?? previouslyFocusedRef.current;
      previouslyFocusedRef.current = null;
      window.setTimeout(() => {
        if (!focusTarget?.isConnected) return;
        if (closedByEscapeRef.current && suppressRestoreFocusRingOnEscape) {
          focusTarget.dataset.suppressRestoredFocusRing = 'true';
          focusTarget.addEventListener('blur', () => {
            delete focusTarget.dataset.suppressRestoredFocusRing;
          }, { once: true });
        }
        closedByEscapeRef.current = false;
        focusTarget.focus({ preventScroll: true });
      }, 0);
    };
  }, [open, suppressRestoreFocusRingOnEscape]);

  useEffect(() => {
    if (!open || modalType !== 'non-modal') return undefined;
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !event.defaultPrevented) {
        closedByEscapeRef.current = true;
        onOpenChange(false);
      }
    };
    document.addEventListener('keydown', closeOnEscape);
    return () => document.removeEventListener('keydown', closeOnEscape);
  }, [modalType, onOpenChange, open]);

  const content = (
    <>
      <DrawerHeader className={headerClassName}>
        <DrawerHeaderTitle
          action={(
            <div className={styles.drawerHeaderActions}>
              {headerActions}
              <Button
                ref={closeButtonRef}
                appearance="subtle"
                icon={<Dismiss24Regular />}
                aria-label={closeLabel}
                title={closeLabel}
                onClick={() => onOpenChange(false)}
              />
            </div>
          )}
        >
          {title}
        </DrawerHeaderTitle>
      </DrawerHeader>
      <DrawerBody className={styles.drawerBody}>{children}</DrawerBody>
      {actions && (
        <DrawerFooter className={[styles.drawerActions, footerClassName].filter(Boolean).join(' ')}>
          {actions}
        </DrawerFooter>
      )}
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
        className={[
          styles.nonModalDrawer,
          variant === 'peek' ? styles.peekDrawer : '',
          variant === 'peek' && expanded ? styles.peekDrawerExpanded : '',
          drawerClassName,
        ].filter(Boolean).join(' ')}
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
      className={drawerClassName}
    >
      {content}
    </OverlayDrawer>
  );
};
