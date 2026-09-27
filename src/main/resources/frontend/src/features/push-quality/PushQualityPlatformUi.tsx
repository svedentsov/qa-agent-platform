import {
  Badge,
  Button as PlatformButton,
  type ButtonProps as PlatformButtonProps,
  FeedbackBanner,
  Field as PlatformField,
  Fieldset as PlatformFieldset,
  Input as PlatformInput,
  type InputProps as PlatformInputProps,
  PageState,
  type PageStateVariant,
  Select as PlatformSelect,
  type SelectOption,
  type SelectProps as PlatformSelectProps,
  Textarea as PlatformTextarea,
  type TextareaProps as PlatformTextareaProps,
} from '../../components';
import { Spinner as PlatformSpinner } from '../../components/shared/atoms';
import {
  SemanticButton as PlatformSemanticButton,
  type SemanticButtonProps as PlatformSemanticButtonProps,
} from '../../components/elements/SemanticButton';
import React, {
  forwardRef,
  type HTMLAttributes,
  type ReactElement,
  type ReactNode,
} from 'react';
import styles from './PushQualityPlatformUi.module.css';

export type PushStatusTone =
  | 'neutral'
  | 'brand'
  | 'success'
  | 'warning'
  | 'danger'
  | 'informative';

export interface PushButtonProps extends PlatformButtonProps {}

/** Canonical platform button with the former icon-only inference kept locally. */
export const PushButton = forwardRef<HTMLButtonElement, PushButtonProps>(({
  as,
  children,
  icon,
  iconOnly,
  type,
  ...props
}, ref) => (
  <PlatformButton
    {...props}
    ref={ref}
    as={as}
    icon={icon}
    iconOnly={iconOnly ?? (icon != null && children == null)}
    type={as === 'a' ? type : (type ?? 'button')}
  >
    {children}
  </PlatformButton>
));

PushButton.displayName = 'PushButton';

export interface PushSemanticButtonProps extends PlatformSemanticButtonProps {}

export const PushSemanticButton = forwardRef<
  HTMLButtonElement,
  PushSemanticButtonProps
>((props, ref) => (
  <PlatformSemanticButton {...props} ref={ref} />
));

PushSemanticButton.displayName = 'PushSemanticButton';

type PushInputChangeData = { value: string };

export interface PushInputProps extends Omit<
  PlatformInputProps,
  'onChange' | 'size'
> {
  appearance?: string;
  size?: 'small' | 'medium' | 'large';
  onChange?: (
    event: React.ChangeEvent<HTMLInputElement>,
    data: PushInputChangeData,
  ) => void;
}

export const PushInput = forwardRef<HTMLInputElement, PushInputProps>(({
  appearance: _appearance,
  size,
  onChange,
  ...props
}, ref) => (
  <PlatformInput
    {...props}
    ref={ref}
    inputSize={size}
    onChange={event => onChange?.(event, { value: event.currentTarget.value })}
  />
));

PushInput.displayName = 'PushInput';

const optionText = (children: ReactNode): string => React.Children.toArray(
  children,
).map(child => (
  typeof child === 'string' || typeof child === 'number' ? String(child) : ''
)).join('');

const collectOptions = (children: ReactNode, result: SelectOption[]): void => {
  React.Children.forEach(children, child => {
    if (!React.isValidElement(child)) return;
    if (child.type === React.Fragment) {
      collectOptions(child.props.children, result);
      return;
    }
    if (child.type !== 'option') return;
    const props = child.props as React.OptionHTMLAttributes<HTMLOptionElement>;
    const label = optionText(props.children);
    result.push({
      value: String(props.value ?? label),
      label,
      disabled: props.disabled,
    });
  });
};

export interface PushSelectProps extends Omit<
  PlatformSelectProps,
  'children' | 'onChange' | 'options' | 'size'
> {
  appearance?: string;
  children?: ReactNode;
  options?: SelectOption[];
  size?: 'small' | 'medium' | 'large';
  onChange?: (
    event: React.ChangeEvent<HTMLSelectElement>,
    data: PushInputChangeData,
  ) => void;
}

export const PushSelect = forwardRef<HTMLSelectElement, PushSelectProps>(({
  appearance: _appearance,
  children,
  options,
  size,
  onChange,
  ...props
}, ref) => {
  const childOptions: SelectOption[] = [];
  collectOptions(children, childOptions);

  return (
    <PlatformSelect
      {...props}
      ref={ref}
      options={options ?? childOptions}
      selectSize={size}
      onChange={event => onChange?.(event, { value: event.currentTarget.value })}
    />
  );
});

PushSelect.displayName = 'PushSelect';

export interface PushTextareaProps extends Omit<
  PlatformTextareaProps,
  'onChange'
> {
  appearance?: string;
  resize?: 'none' | 'both' | 'horizontal' | 'vertical';
  size?: 'small' | 'medium' | 'large';
  onChange?: (
    event: React.ChangeEvent<HTMLTextAreaElement>,
    data: PushInputChangeData,
  ) => void;
}

export const PushTextarea = forwardRef<HTMLTextAreaElement, PushTextareaProps>(({
  appearance: _appearance,
  resize,
  size,
  onChange,
  className = '',
  ...props
}, ref) => (
  <PlatformTextarea
    {...props}
    ref={ref}
    textareaSize={size}
    className={`${styles.textarea} ${className}`.trim()}
    data-resize={resize}
    onChange={event => onChange?.(event, { value: event.currentTarget.value })}
  />
));

PushTextarea.displayName = 'PushTextarea';

export interface PushFieldProps {
  label?: ReactNode;
  children: ReactNode;
  required?: boolean;
  className?: string;
  hint?: ReactNode;
  validationMessage?: ReactNode;
  validationState?: 'none' | 'error' | 'warning' | 'success';
}

export const PushField = ({
  label,
  children,
  required,
  className = '',
  hint,
  validationMessage,
  validationState = 'none',
}: PushFieldProps) => {
  const error = validationState === 'error' ? validationMessage : undefined;
  const resolvedHint = error ? hint : validationMessage ?? hint;

  if (label == null) {
    return (
      <div
        className={`${styles.unlabelledField} ${className}`.trim()}
        data-validation-state={validationState}
      >
        {children}
        {validationMessage && (
          <span
            className={styles.fieldMessage}
            role={validationState === 'error' ? 'alert' : 'status'}
          >
            {validationMessage}
          </span>
        )}
      </div>
    );
  }

  return (
    <PlatformField
      label={label}
      required={required}
      className={className}
      hint={resolvedHint}
      error={error}
    >
      {children}
    </PlatformField>
  );
};

export interface PushFieldsetProps {
  legend: ReactNode;
  children: ReactNode;
  required?: boolean;
  disabled?: boolean;
  className?: string;
  hint?: ReactNode;
  validationMessage?: ReactNode;
  validationState?: 'none' | 'error' | 'warning' | 'success';
}

export const PushFieldset = ({
  legend,
  children,
  required,
  disabled,
  className = '',
  hint,
  validationMessage,
  validationState = 'none',
}: PushFieldsetProps) => {
  const error = validationState === 'error' ? validationMessage : undefined;
  const resolvedHint = error ? hint : validationMessage ?? hint;

  return (
    <PlatformFieldset
      legend={legend}
      required={required}
      disabled={disabled}
      className={className}
      hint={resolvedHint}
      error={error}
    >
      {children}
    </PlatformFieldset>
  );
};

type PushSpinnerSize = 'tiny' | 'small' | 'medium' | 'large' | number;

export interface PushSpinnerProps {
  size?: PushSpinnerSize;
  label?: ReactNode;
  className?: string;
  'aria-label'?: string;
}

const SPINNER_SIZE: Record<Exclude<PushSpinnerSize, number>, number> = {
  tiny: 14,
  small: 16,
  medium: 20,
  large: 28,
};

export const PushSpinner = ({
  size = 'medium',
  label,
  className = '',
  'aria-label': ariaLabel,
}: PushSpinnerProps) => {
  const resolvedSize = typeof size === 'number' ? size : SPINNER_SIZE[size];
  const accessibleLabel = ariaLabel
    ?? (typeof label === 'string' ? label : 'Загрузка');

  return (
    <span
      className={`${styles.spinner} ${className}`.trim()}
      role="status"
      aria-label={accessibleLabel}
    >
      <span aria-hidden="true">
        <PlatformSpinner size={resolvedSize} />
      </span>
      {label && <span className={styles.spinnerLabel}>{label}</span>}
    </span>
  );
};

type PushFeedbackTone = 'info' | 'success' | 'warning' | 'error';

export interface PushFeedbackBannerProps extends Omit<
  HTMLAttributes<HTMLDivElement>,
  'role' | 'title'
> {
  intent?: PushFeedbackTone;
  layout?: 'singleline' | 'multiline';
  title?: ReactNode;
}

export const PushFeedbackBanner = ({
  intent = 'info',
  layout: _layout,
  title,
  children,
  className = '',
  ...props
}: PushFeedbackBannerProps) => (
  <FeedbackBanner
    {...props}
    className={className}
    tone={intent}
    title={title}
    body={children}
    data-push-feedback-banner="true"
  />
);

export const PushFeedbackBody = ({
  children,
  className = '',
  ...props
}: HTMLAttributes<HTMLDivElement>) => (
  <div
    {...props}
    className={`${styles.feedbackBody} ${className}`.trim()}
    data-push-feedback-body="true"
  >
    {children}
  </div>
);

export const PushFeedbackTitle = ({
  children,
  className = '',
  ...props
}: HTMLAttributes<HTMLElement>) => (
  <strong {...props} className={`${styles.feedbackTitle} ${className}`.trim()}>
    {children}
  </strong>
);

export const PushFeedbackActions = ({
  children,
  className = '',
  ...props
}: HTMLAttributes<HTMLDivElement>) => (
  <div
    {...props}
    className={`${styles.feedbackActions} ${className}`.trim()}
    role="group"
    aria-label={props['aria-label'] ?? 'Действия уведомления'}
    data-push-feedback-actions="true"
  >
    {children}
  </div>
);

type PushTextTag = keyof Pick<
  React.JSX.IntrinsicElements,
  'span' | 'p' | 'div' | 'label' | 'h1' | 'h2' | 'h3' | 'h4' | 'strong' | 'small'
>;

export interface PushTextProps extends Omit<
  HTMLAttributes<HTMLElement>,
  'style'
> {
  as?: PushTextTag;
  block?: boolean;
  size?: number;
  truncate?: boolean;
  weight?: 'regular' | 'medium' | 'semibold' | 'bold';
}

export const PushText = ({
  as: Tag = 'span',
  block = false,
  size,
  truncate = false,
  weight = 'regular',
  className = '',
  ...props
}: PushTextProps) => React.createElement(Tag, {
  ...props,
  className: `${styles.text} ${block ? styles.textBlock : ''} ${
    truncate ? styles.textTruncate : ''
  } ${className}`.trim(),
  'data-size': size,
  'data-weight': weight,
});

const STATUS_VARIANT = {
  neutral: 'neutral',
  brand: 'primary',
  success: 'success',
  warning: 'warning',
  danger: 'danger',
  informative: 'info',
} as const;

export interface PushStatusBadgeProps {
  children: ReactNode;
  tone?: PushStatusTone;
  icon?: ReactElement;
  title?: string;
  className?: string;
}

export const PushStatusBadge = ({
  children,
  tone = 'neutral',
  icon,
  title,
  className = '',
}: PushStatusBadgeProps) => (
  <Badge
    className={className}
    variant={STATUS_VARIANT[tone]}
    data-app-status-badge="true"
    data-tone={tone}
    title={title}
  >
    {icon && <span className={styles.badgeIcon} aria-hidden="true">{icon}</span>}
    {children}
  </Badge>
);

type PushPageStateKind = 'loading' | 'empty' | 'no-results' | 'error';

export interface PushPageStateProps {
  kind: PushPageStateKind;
  title?: ReactNode;
  description?: ReactNode;
  actionLabel?: string;
  onAction?: () => void;
  action?: ReactNode;
  variant?: PageStateVariant;
  className?: string;
}

export const PushPageState = ({
  kind,
  title,
  description,
  actionLabel,
  onAction,
  action,
  variant = 'full',
  className = '',
}: PushPageStateProps) => {
  const resolvedTitle = title ?? (kind === 'no-results' ? 'Ничего не найдено' : undefined);
  const resolvedDescription = description ?? (kind === 'no-results'
    ? 'Измените условия поиска или сбросьте фильтры.'
    : undefined);

  return (
    <div className={`${styles.pageState} ${className}`.trim()}>
      <PageState
        kind={kind === 'no-results' ? 'empty' : kind}
        variant={variant}
        title={resolvedTitle}
        description={resolvedDescription}
        primaryAction={actionLabel && onAction ? {
          label: actionLabel,
          onClick: onAction,
        } : undefined}
      />
      {action && <div className={styles.pageStateAction}>{action}</div>}
    </div>
  );
};

export interface PushProgressBarProps extends Omit<
  React.ProgressHTMLAttributes<HTMLProgressElement>,
  'max' | 'value'
> {
  value?: number | null;
}

export const PushProgressBar = ({
  value = 0,
  className = '',
  ...props
}: PushProgressBarProps) => {
  const normalizedValue = value == null
    ? undefined
    : Math.max(0, Math.min(1, value));

  return (
    <progress
      {...props}
      aria-valuemax={1}
      aria-valuemin={0}
      aria-valuenow={normalizedValue}
      className={`${styles.progress} ${className}`.trim()}
      value={normalizedValue}
      max={1}
    />
  );
};
