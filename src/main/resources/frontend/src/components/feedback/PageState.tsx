import type { HTMLAttributes, MouseEventHandler, ReactNode } from 'react';
import { useId } from 'react';
import { CircleAlert, Inbox, ShieldX } from 'lucide-react';
import { Button } from '../elements/Button';
import styles from './PageState.module.css';

export type PageStateKind = 'loading' | 'empty' | 'error' | 'denied';
export type PageStateVariant = 'full' | 'compact';

export interface PageStateAction {
  label: ReactNode;
  onClick: MouseEventHandler<HTMLButtonElement>;
  ariaLabel?: string;
  disabled?: boolean;
  loading?: boolean;
}

export interface PageStateProps extends Omit<
  HTMLAttributes<HTMLDivElement>,
  'children' | 'role' | 'title'
> {
  kind: PageStateKind;
  title?: ReactNode;
  description?: ReactNode;
  variant?: PageStateVariant;
  /** Повторить операцию после ошибки или сбоя загрузки. */
  onRetry?: MouseEventHandler<HTMLButtonElement>;
  retryLabel?: string;
  retrying?: boolean;
  /** Основное действие для empty/denied и других восстанавливаемых состояний. */
  primaryAction?: PageStateAction;
  actionsLabel?: string;
}

const DEFAULT_COPY: Record<PageStateKind, { title: string; description?: string }> = {
  loading: {
    title: 'Загружаем данные…',
  },
  empty: {
    title: 'Данных пока нет',
    description: 'Здесь появятся данные после первого действия или загрузки.',
  },
  error: {
    title: 'Не удалось загрузить данные',
    description: 'Повторите попытку. Если ошибка сохраняется, обратитесь к администратору.',
  },
  denied: {
    title: 'Нет доступа',
    description: 'У вашей учётной записи нет разрешения на просмотр этого раздела.',
  },
};

const KIND_CLASS: Record<PageStateKind, string> = {
  loading: styles.stateLoading,
  empty: styles.stateEmpty,
  error: styles.stateError,
  denied: styles.stateDenied,
};

const StateVisual = ({ kind }: { kind: PageStateKind }) => {
  if (kind === 'loading') {
    return <span className={styles.loader} data-page-state-loader aria-hidden="true" />;
  }

  const Icon = kind === 'empty' ? Inbox : kind === 'denied' ? ShieldX : CircleAlert;
  return <Icon size={28} strokeWidth={1.8} aria-hidden="true" />;
};

export const PageState = ({
  kind,
  title,
  description,
  variant = 'full',
  onRetry,
  retryLabel = 'Повторить',
  retrying = false,
  primaryAction,
  actionsLabel = 'Действия состояния страницы',
  className = '',
  ...htmlProps
}: PageStateProps) => {
  const titleId = useId();
  const descriptionId = useId();
  const defaults = DEFAULT_COPY[kind];
  const resolvedTitle = title ?? defaults.title;
  const resolvedDescription = description ?? defaults.description;
  const role = kind === 'error' ? 'alert' : 'status';
  const hasActions = kind !== 'loading' && Boolean(primaryAction || onRetry);

  return (
    <div
      {...htmlProps}
      className={`${styles.state} ${styles[variant]} ${KIND_CLASS[kind]} ${className}`.trim()}
      data-kind={kind}
      data-variant={variant}
      role={role}
      aria-live={role === 'alert' ? 'assertive' : 'polite'}
      aria-atomic="true"
      aria-busy={kind === 'loading' ? 'true' : undefined}
      aria-labelledby={titleId}
      aria-describedby={resolvedDescription ? descriptionId : undefined}
    >
      <span className={styles.visual} aria-hidden="true">
        <StateVisual kind={kind} />
      </span>

      <div className={styles.copy}>
        <h2 className={styles.title} id={titleId}>{resolvedTitle}</h2>
        {resolvedDescription && (
          <div className={styles.description} id={descriptionId}>
            {resolvedDescription}
          </div>
        )}
      </div>

      {hasActions && (
        <div className={styles.actions} role="group" aria-label={actionsLabel}>
          {primaryAction && (
            <Button
              variant="primary"
              size="medium"
              aria-label={primaryAction.ariaLabel}
              disabled={primaryAction.disabled}
              loading={primaryAction.loading}
              onClick={primaryAction.onClick}
            >
              {primaryAction.label}
            </Button>
          )}
          {onRetry && (
            <Button
              variant={primaryAction ? 'secondary' : 'primary'}
              size="medium"
              loading={retrying}
              onClick={onRetry}
            >
              {retryLabel}
            </Button>
          )}
        </div>
      )}
    </div>
  );
};

export default PageState;
