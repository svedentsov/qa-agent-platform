import React, { type ReactNode } from 'react';
import {
  PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import styles from './PushPersonalizationLabWorkspace.module.css';

type Props = {
  children: ReactNode;
  description: ReactNode;
  id: string;
  number: number;
  status: ReactNode;
  statusTone?: PushStatusTone;
  title: string;
  wide?: boolean;
};

export const PushPersonalizationWorkflowStep: React.FC<Props> = ({
  children,
  description,
  id,
  number,
  status,
  statusTone = 'neutral',
  title,
  wide = false,
}) => {
  const headingId = `${id}-title`;

  return (
    <section
      id={id}
      aria-labelledby={headingId}
      className={`${styles.stepCard} ${wide ? styles.wideStep : ''}`.trim()}
    >
      <header className={styles.stepHeader}>
        <div className={styles.stepLead}>
          <span className={styles.stepNumber} aria-hidden="true">
            {number}
          </span>
          <div>
            <h2 id={headingId}>{title}</h2>
            <p>{description}</p>
          </div>
        </div>
        <PushStatusBadge tone={statusTone}>{status}</PushStatusBadge>
      </header>
      {children}
    </section>
  );
};
