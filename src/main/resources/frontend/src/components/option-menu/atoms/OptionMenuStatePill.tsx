import styles from '../styles/OptionMenu.module.css';

export interface OptionMenuStatePillProps {
  enabled: boolean;
  enabledLabel?: string;
  disabledLabel?: string;
}

/** Atom: terse binary state used as trailing metadata in an option row. */
export const OptionMenuStatePill = ({
  enabled,
  enabledLabel = 'Вкл',
  disabledLabel = 'Выкл',
}: OptionMenuStatePillProps) => (
  <span
    className={styles.statePill}
    data-enabled={enabled}
    aria-hidden="true"
  >
    {enabled ? enabledLabel : disabledLabel}
  </span>
);

