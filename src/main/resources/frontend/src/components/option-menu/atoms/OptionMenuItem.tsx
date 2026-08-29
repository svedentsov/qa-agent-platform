import {
  useId,
  type ButtonHTMLAttributes,
  type KeyboardEventHandler,
  type ReactNode,
} from 'react';
import styles from '../styles/OptionMenu.module.css';

export type OptionMenuCountTone =
  | 'neutral'
  | 'info'
  | 'success'
  | 'warning'
  | 'danger';

export type OptionMenuItemRole =
  | 'radio'
  | 'checkbox'
  | 'switch'
  | 'menuitemradio';

export interface OptionMenuItemProps extends Omit<
ButtonHTMLAttributes<HTMLButtonElement>,
'children' | 'role' | 'aria-checked'
> {
  label: string;
  checked: boolean;
  role: OptionMenuItemRole;
  count?: number;
  countTone?: OptionMenuCountTone;
  meta?: ReactNode;
  onKeyDown?: KeyboardEventHandler<HTMLButtonElement>;
}

const optionCountFormat = new Intl.NumberFormat('ru-RU');

/** Atom: one selectable row shared by filters and context option menus. */
export const OptionMenuItem = ({
  label,
  checked,
  role,
  count,
  countTone = 'neutral',
  meta,
  className = '',
  ...buttonProps
}: OptionMenuItemProps) => {
  const generatedDescriptionId = useId();
  const countDescriptionId = count == null
    ? undefined
    : `option-menu-count-${generatedDescriptionId}`;
  const formattedCount = count == null
    ? null
    : optionCountFormat.format(count);

  return (
    <button
      {...buttonProps}
      type={buttonProps.type ?? 'button'}
      role={role}
      aria-checked={checked}
      aria-label={buttonProps['aria-label'] ?? label}
      aria-describedby={buttonProps['aria-describedby'] ?? countDescriptionId}
      className={[styles.item, className].filter(Boolean).join(' ')}
      data-option-menu-item="true"
    >
      <span className={styles.itemLabel}>{label}</span>
      {(formattedCount != null || meta != null) && (
        <span
          className={styles.itemMeta}
          data-empty={count === 0 || undefined}
        >
          {formattedCount != null && (
            <span
              id={countDescriptionId}
              className={styles.itemCount}
              data-tone={countTone}
              title={`Всего записей: ${formattedCount}`}
            >
              {formattedCount}
            </span>
          )}
          {meta}
        </span>
      )}
    </button>
  );
};

