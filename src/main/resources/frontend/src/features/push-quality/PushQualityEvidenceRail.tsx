import { X } from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useRef,
  type KeyboardEvent,
  type ReactNode,
} from 'react';

import { PushButton } from './PushQualityPlatformUi';

export type PushQualityEvidenceRailClassNames = {
  rail: string;
  header: string;
  eyebrow?: string;
  scroll: string;
  footer: string;
};

export type PushQualityEvidenceRailProps = {
  headingId: string;
  focusKey: string;
  title: ReactNode;
  subtitle?: ReactNode;
  eyebrow?: ReactNode;
  children: ReactNode;
  footer: ReactNode;
  modal: boolean;
  classNames: PushQualityEvidenceRailClassNames;
  closeLabel?: string;
  testId?: string;
  onClose: () => void;
};

/**
 * Shared accessible shell for push-quality evidence surfaces.
 *
 * Feature workspaces own their factual evidence sections. This component owns
 * only the cross-surface rail contract: focus entry, Escape, modal focus trap,
 * background scroll locking, labelled semantics, and the common close action.
 */
export const PushQualityEvidenceRail = ({
  headingId,
  focusKey,
  title,
  subtitle,
  eyebrow,
  children,
  footer,
  modal,
  classNames,
  closeLabel = 'Закрыть панель доказательств',
  testId,
  onClose,
}: PushQualityEvidenceRailProps) => {
  const railRef = useRef<HTMLElement>(null);
  const headingRef = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    headingRef.current?.focus();
  }, [focusKey]);

  useEffect(() => {
    if (!modal) return undefined;
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      document.body.style.overflow = previousOverflow;
    };
  }, [modal]);

  const handleKeyDown = useCallback((event: KeyboardEvent<HTMLElement>) => {
    if (event.key === 'Escape') {
      event.preventDefault();
      onClose();
      return;
    }
    if (!modal || event.key !== 'Tab') return;

    const focusable = Array.from(railRef.current?.querySelectorAll<HTMLElement>(
      'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [contenteditable="true"], [tabindex]:not([tabindex="-1"])',
    ) ?? []).filter(element => !element.hasAttribute('hidden'));

    if (focusable.length === 0) {
      event.preventDefault();
      headingRef.current?.focus();
      return;
    }

    const first = focusable[0];
    const last = focusable.at(-1)!;
    if (event.shiftKey && (
      document.activeElement === first
      || document.activeElement === headingRef.current
    )) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  }, [modal, onClose]);

  return (
    <aside
      ref={railRef}
      className={classNames.rail}
      data-testid={testId}
      role={modal ? 'dialog' : undefined}
      aria-modal={modal || undefined}
      aria-labelledby={headingId}
      onKeyDown={handleKeyDown}
    >
      <header className={classNames.header}>
        <div>
          {eyebrow && <span className={classNames.eyebrow}>{eyebrow}</span>}
          <h2 id={headingId} ref={headingRef} tabIndex={-1}>{title}</h2>
          {subtitle && <p>{subtitle}</p>}
        </div>
        <PushButton
          appearance="transparent"
          icon={<X aria-hidden="true" />}
          aria-label={closeLabel}
          onClick={onClose}
        />
      </header>

      <div className={classNames.scroll}>{children}</div>
      <footer className={classNames.footer}>{footer}</footer>
    </aside>
  );
};
