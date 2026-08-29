import { X } from 'lucide-react';
import {
  useEffect,
  useId,
  useRef,
  type ReactNode,
  type WheelEvent,
} from 'react';
import { createPortal } from 'react-dom';
import { Button } from '../elements/Button';
import styles from './DetailsDrawer.module.css';

export type DetailsDrawerPosition = 'start' | 'end';
export type DetailsDrawerSize = 'small' | 'medium' | 'large' | 'full';
export type DetailsDrawerModalType = 'modal' | 'non-modal' | 'alert';
export type DetailsDrawerVariant = 'default' | 'peek';

export interface DetailsDrawerProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: ReactNode;
  children: ReactNode;
  actions?: ReactNode;
  position?: DetailsDrawerPosition;
  size?: DetailsDrawerSize;
  modalType?: DetailsDrawerModalType;
  closeLabel?: string;
  ariaLabel?: string;
  headerActions?: ReactNode;
  headerClassName?: string;
  footerClassName?: string;
  drawerClassName?: string;
  expanded?: boolean;
  variant?: DetailsDrawerVariant;
  restoreFocusTarget?: () => HTMLElement | null;
  suppressRestoreFocusRingOnEscape?: boolean;
}

/**
 * Organism: reusable non-blocking details surface composed from the global
 * Button atom and stable header, body and footer regions.
 */
export const DetailsDrawer = ({
  open,
  onOpenChange,
  title,
  children,
  actions,
  position = 'end',
  size = 'medium',
  modalType = 'non-modal',
  closeLabel = 'Закрыть панель',
  ariaLabel,
  headerActions,
  headerClassName = '',
  footerClassName = '',
  drawerClassName = '',
  expanded = false,
  variant = 'default',
  restoreFocusTarget,
  suppressRestoreFocusRingOnEscape = false,
}: DetailsDrawerProps) => {
  const closeButtonRef = useRef<HTMLButtonElement>(null);
  const drawerBodyRef = useRef<HTMLDivElement>(null);
  const previouslyFocusedRef = useRef<HTMLElement | null>(null);
  const restoreFocusTargetRef = useRef(restoreFocusTarget);
  const wasOpenRef = useRef(false);
  const closedByEscapeRef = useRef(false);
  const titleId = `details-drawer-title-${useId().replace(/:/g, '')}`;

  restoreFocusTargetRef.current = restoreFocusTarget;

  if (open && !wasOpenRef.current && typeof document !== 'undefined') {
    previouslyFocusedRef.current = document.activeElement instanceof HTMLElement
      ? document.activeElement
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
    if (!open) return undefined;
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || event.defaultPrevented) return;
      closedByEscapeRef.current = true;
      onOpenChange(false);
    };
    document.addEventListener('keydown', closeOnEscape);
    return () => document.removeEventListener('keydown', closeOnEscape);
  }, [onOpenChange, open]);

  const scrollBodyFromDrawerChrome = (event: WheelEvent<HTMLElement>) => {
    if (event.ctrlKey || event.metaKey || event.deltaY === 0) return;

    const drawerBody = drawerBodyRef.current;
    const target = event.target as Node;
    if (!drawerBody || drawerBody.contains(target)) return;

    const maxScrollTop = Math.max(
      0,
      drawerBody.scrollHeight - drawerBody.clientHeight,
    );
    const nextScrollTop = Math.min(
      maxScrollTop,
      Math.max(0, drawerBody.scrollTop + event.deltaY),
    );
    if (nextScrollTop === drawerBody.scrollTop) return;

    event.preventDefault();
    drawerBody.scrollTop = nextScrollTop;
  };

  if (!open || typeof document === 'undefined') return null;

  return createPortal(
    <aside
      className={`${styles.drawer} ${drawerClassName}`.trim()}
      role={modalType === 'alert' ? 'alertdialog' : 'dialog'}
      aria-modal={modalType === 'non-modal' ? undefined : true}
      aria-labelledby={!ariaLabel && title ? titleId : undefined}
      aria-label={ariaLabel ?? (typeof title === 'string' ? title : undefined)}
      data-details-drawer="true"
      data-modal-type={modalType}
      data-position={position}
      data-size={size}
      data-variant={variant}
      data-expanded={expanded || undefined}
      onWheel={scrollBodyFromDrawerChrome}
    >
      <header
        className={`${styles.drawerHeader} ${headerClassName}`.trim()}
        data-details-drawer-header="true"
      >
        <div
          id={titleId}
          className={styles.drawerHeading}
          data-details-drawer-heading="true"
        >
          {title}
        </div>
        <div
          className={styles.drawerHeaderActions}
          data-details-drawer-header-actions="true"
        >
          {headerActions}
          <Button
            ref={closeButtonRef}
            type="button"
            appearance="transparent"
            icon={<X aria-hidden="true" />}
            iconOnly
            className={styles.drawerClose}
            aria-label={closeLabel}
            title={closeLabel}
            onClick={() => onOpenChange(false)}
          />
        </div>
      </header>
      <div
        ref={drawerBodyRef}
        className={styles.drawerBody}
        data-details-drawer-body="true"
        data-native-scrollbar-appearance="compact"
      >
        {children}
      </div>
      {actions && (
        <footer
          className={`${styles.drawerFooter} ${footerClassName}`.trim()}
          data-details-drawer-footer="true"
        >
          {actions}
        </footer>
      )}
    </aside>,
    document.body,
  );
};
