import { useEffect, useRef, type ReactNode } from 'react';

import { DetailsDrawer } from '../../components/details-drawer';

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

/** Content adapter for the two evidence workspaces; DetailsDrawer owns the rail shell. */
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
  const headingRef = useRef<HTMLHeadingElement>(null);

  useEffect(() => {
    headingRef.current?.focus();
  }, [focusKey]);

  return (
    <DetailsDrawer
      open
      inline={!modal}
      modalType={modal ? 'modal' : 'non-modal'}
      semanticRole={modal ? 'dialog' : 'complementary'}
      ariaLabel={typeof title === 'string' ? title : undefined}
      width={modal ? 'min(440px, 94vw)' : undefined}
      onOpenChange={(open) => { if (!open) onClose(); }}
      title={(
        <div>
          {eyebrow && <span className={classNames.eyebrow}>{eyebrow}</span>}
          <h2 id={headingId} ref={headingRef} tabIndex={-1}>{title}</h2>
          {subtitle && <p>{subtitle}</p>}
        </div>
      )}
      actions={footer}
      drawerClassName={classNames.rail}
      headerClassName={classNames.header}
      footerClassName={classNames.footer}
      closeLabel={closeLabel}
      testId={testId}
    >
      <div className={classNames.scroll}>{children}</div>
    </DetailsDrawer>
  );
};
