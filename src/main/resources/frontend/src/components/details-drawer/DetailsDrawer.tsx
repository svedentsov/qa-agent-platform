import { X } from 'lucide-react';
import {
  useEffect,
  useId,
  useRef,
  useState,
  type ReactNode,
  type WheelEvent,
} from 'react';
import { createPortal } from 'react-dom';
import { Button } from '../elements/Button';
import {
  useDialogDismissGuard,
  type DialogBeforeClose,
  type DialogDismissReason,
} from '../../hooks/useDialogDismissGuard';
import { useDialogFocusTrap } from '../../hooks/useDialogFocusTrap';
import { cspClassName } from '../../security/cspDynamicStyles';
import { DetailsDrawerActionBarPortalContext } from './DetailsDrawerActionBarPortalContext';
import styles from './DetailsDrawer.module.css';

export type DetailsDrawerPosition = 'start' | 'end';
export type DetailsDrawerSize = 'small' | 'medium' | 'large' | 'full';
export type DetailsDrawerModalType = 'modal' | 'non-modal' | 'alert';
export type DetailsDrawerVariant = 'default' | 'peek';
export type DetailsDrawerRole = 'dialog' | 'alertdialog' | 'complementary';

export interface DetailsDrawerProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: ReactNode;
  children: ReactNode;
  actions?: ReactNode;
  position?: DetailsDrawerPosition;
  size?: DetailsDrawerSize;
  modalType?: DetailsDrawerModalType;
  semanticRole?: DetailsDrawerRole;
  beforeClose?: DialogBeforeClose;
  closeOnBackdrop?: boolean;
  width?: string | number;
  closeLabel?: string;
  showHeader?: boolean;
  showCloseButton?: boolean;
  closeButtonClassName?: string;
  headerActionsClassName?: string;
  ariaLabel?: string;
  headerActions?: ReactNode;
  headerClassName?: string;
  footerClassName?: string;
  drawerClassName?: string;
  expanded?: boolean;
  variant?: DetailsDrawerVariant;
  /** Render the shared drawer shell in its parent layout instead of portaling it. */
  inline?: boolean;
  manageFocus?: boolean;
  dismissOnEscape?: boolean;
  testId?: string;
  id?: string;
  restoreFocusTarget?: () => HTMLElement | null;
  suppressRestoreFocusRingOnEscape?: boolean;
}

/** Shared details surface with non-modal, modal, and alert presentation modes. */
export const DetailsDrawer = ({
  open,
  onOpenChange,
  title,
  children,
  actions,
  position = 'end',
  size = 'medium',
  modalType = 'non-modal',
  semanticRole,
  beforeClose,
  closeOnBackdrop = true,
  width,
  closeLabel = 'Закрыть панель',
  showHeader = true,
  showCloseButton = true,
  closeButtonClassName = '',
  headerActionsClassName = '',
  ariaLabel,
  headerActions,
  headerClassName = '',
  footerClassName = '',
  drawerClassName = '',
  expanded = false,
  variant = 'default',
  inline = false,
  manageFocus = true,
  dismissOnEscape = true,
  testId,
  id,
  restoreFocusTarget,
  suppressRestoreFocusRingOnEscape = false,
}: DetailsDrawerProps) => {
  const closeButtonRef = useRef<HTMLButtonElement>(null);
  const drawerRef = useRef<HTMLElement>(null);
  const drawerBodyRef = useRef<HTMLDivElement>(null);
  const [actionBarPortalTarget, setActionBarPortalTarget] = useState<
    HTMLDivElement | null
  >(null);
  const previouslyFocusedRef = useRef<HTMLElement | null>(null);
  const restoreFocusTargetRef = useRef(restoreFocusTarget);
  const wasOpenRef = useRef(false);
  const closedByEscapeRef = useRef(false);
  const pendingDismissReasonRef = useRef<DialogDismissReason | null>(null);
  const titleId = `details-drawer-title-${useId().replace(/:/g, '')}`;
  const hasModalSemantics = modalType !== 'non-modal';
  const usesModalBehavior = hasModalSemantics && !inline;

  const guardedBeforeClose = (reason: DialogDismissReason) => {
    pendingDismissReasonRef.current = null;
    const decision = beforeClose?.(reason) ?? true;
    if (typeof decision === 'boolean') {
      if (decision) pendingDismissReasonRef.current = reason;
      return decision;
    }
    return decision.then((allowed) => {
      if (allowed) pendingDismissReasonRef.current = reason;
      return allowed;
    });
  };
  const requestClose = useDialogDismissGuard({
    onClose: () => {
      closedByEscapeRef.current = pendingDismissReasonRef.current === 'escape';
      pendingDismissReasonRef.current = null;
      onOpenChange(false);
    },
    beforeClose: guardedBeforeClose,
  });

  useDialogFocusTrap({
    isOpen: open && usesModalBehavior && manageFocus,
    onClose: () => {
      if (dismissOnEscape) requestClose('escape');
    },
    containerRef: drawerRef,
  });

  restoreFocusTargetRef.current = restoreFocusTarget;

  if (open && !wasOpenRef.current && typeof document !== 'undefined') {
    previouslyFocusedRef.current = document.activeElement instanceof HTMLElement
      ? document.activeElement
      : null;
  }
  wasOpenRef.current = open;

  useEffect(() => {
    if (!open) return undefined;
    const timer = usesModalBehavior || !manageFocus
      ? undefined
      : window.setTimeout(() => closeButtonRef.current?.focus(), 0);
    return () => {
      if (timer !== undefined) window.clearTimeout(timer);
      if (!manageFocus) {
        previouslyFocusedRef.current = null;
        return;
      }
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
  }, [manageFocus, open, suppressRestoreFocusRingOnEscape, usesModalBehavior]);

  useEffect(() => {
    if (!open || usesModalBehavior || !dismissOnEscape) return undefined;
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || event.defaultPrevented) return;
      event.preventDefault();
      requestClose('escape');
    };
    document.addEventListener('keydown', closeOnEscape);
    return () => document.removeEventListener('keydown', closeOnEscape);
  }, [dismissOnEscape, open, requestClose, usesModalBehavior]);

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

  const drawer = (
    <DetailsDrawerActionBarPortalContext.Provider value={actionBarPortalTarget}>
      <aside
        ref={drawerRef}
        className={cspClassName(
          width === undefined || inline
            ? undefined
            : {
                '--details-drawer-custom-width': typeof width === 'number'
                  ? `${width}px`
                  : width,
              },
          `${styles.drawer} ${drawerClassName}`.trim(),
        )}
        role={semanticRole ?? (modalType === 'alert' ? 'alertdialog' : 'dialog')}
        aria-modal={hasModalSemantics ? true : undefined}
        aria-labelledby={!ariaLabel && title ? titleId : undefined}
        aria-label={ariaLabel ?? (typeof title === 'string' ? title : undefined)}
        tabIndex={usesModalBehavior ? -1 : undefined}
        data-details-drawer="true"
        data-modal-type={modalType}
        data-position={position}
        data-size={size}
        data-variant={variant}
        data-expanded={expanded || undefined}
        data-inline={inline || undefined}
        data-custom-width={width !== undefined && !inline ? 'true' : undefined}
        data-testid={testId}
        id={id}
        onWheel={scrollBodyFromDrawerChrome}
        onClick={usesModalBehavior ? (event) => event.stopPropagation() : undefined}
      >
        {showHeader && (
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
              className={`${styles.drawerHeaderActions} ${headerActionsClassName}`.trim()}
              data-details-drawer-header-actions="true"
            >
              {headerActions}
              {showCloseButton && (
                <Button
                  ref={closeButtonRef}
                  type="button"
                  appearance="transparent"
                  icon={<X aria-hidden="true" />}
                  iconOnly
                  className={`${styles.drawerClose} ${closeButtonClassName}`.trim()}
                  aria-label={closeLabel}
                  title={closeLabel}
                  data-button-height="auto"
                  data-button-width="auto"
                  onClick={() => requestClose('close-button')}
                />
              )}
            </div>
          </header>
        )}
        <div
          ref={drawerBodyRef}
          className={styles.drawerBody}
          data-details-drawer-body="true"
          data-native-scrollbar-appearance="compact"
        >
          {children}
        </div>
        <div
          ref={setActionBarPortalTarget}
          className={styles.actionBarPortal}
          data-details-drawer-action-bar-portal="true"
        />
        {actions && (
          <footer
            className={`${styles.drawerFooter} ${footerClassName}`.trim()}
            data-details-drawer-footer="true"
          >
            {actions}
          </footer>
        )}
      </aside>
    </DetailsDrawerActionBarPortalContext.Provider>
  );

  if (inline) return drawer;
  if (!usesModalBehavior) return createPortal(drawer, document.body);

  return createPortal(
    <div
      className={styles.modalOverlay}
      data-details-drawer-backdrop="true"
      data-position={position}
      onClick={() => {
        if (closeOnBackdrop) requestClose('backdrop');
      }}
    >
      {drawer}
    </div>,
    document.body,
  );
};
