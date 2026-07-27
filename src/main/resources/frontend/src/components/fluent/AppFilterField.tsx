import type { ReactNode } from 'react';
import {
  Field,
  Tooltip,
  type FieldProps,
} from '@fluentui/react-components';
import styles from './AppFluent.module.css';

interface AppFilterFieldProps extends Omit<FieldProps, 'children' | 'hint' | 'label'> {
  label: ReactNode;
  description?: string;
  children: FieldProps['children'];
}

export const AppFilterField = ({
  label,
  description,
  children,
  ...fieldProps
}: AppFilterFieldProps) => {
  const resolvedLabel = description ? (
    <Tooltip
      content={description}
      relationship="description"
      positioning="above-start"
      withArrow
    >
      <span
        className={styles.filterFieldLabel}
        data-app-filter-field-label="described"
        tabIndex={0}
      >
        {label}
      </span>
    </Tooltip>
  ) : label;

  return (
    <Field
      {...fieldProps}
      label={{ children: resolvedLabel }}
      hint={description ? {
        children: <span data-app-filter-field-hint="true">{description}</span>,
        className: styles.filterFieldHint,
      } : undefined}
    >
      {children}
    </Field>
  );
};
