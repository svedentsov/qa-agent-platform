import type { HTMLAttributes, ReactNode } from 'react';
import { useId } from 'react';
import {
  CircleCheck,
  CircleX,
  Info,
  TriangleAlert,
  X,
} from 'lucide-react';
import styles from './FeedbackBanner.module.css';

export type FeedbackBannerTone = 'info' | 'success' | 'warning' | 'error';

export interface FeedbackBannerProps extends Omit<
  HTMLAttributes<HTMLDivElement>,
  'children' | 'role' | 'title'
> {
  /** Семантический тип сообщения. Ошибка объявляется немедленно, остальные типы — вежливо. */
  tone?: FeedbackBannerTone;
  /** Короткий заголовок сообщения. */
  title?: ReactNode;
  /** Основной текст сообщения. */
  body?: ReactNode;
  /** Удобный алиас для body при миграции существующего содержимого MessageBar. */
  children?: ReactNode;
  /** Кнопки или ссылки, связанные с сообщением. */
  actions?: ReactNode;
  /** Показывает кнопку закрытия и вызывается при её нажатии. */
  onDismiss?: () => void;
  /** Доступное имя кнопки закрытия. */
  dismissLabel?: string;
  /** Доступное имя группы действий. */
  actionsLabel?: string;
}

const TONE_COPY: Record<FeedbackBannerTone, string> = {
  info: 'Информация',
  success: 'Успешно',
  warning: 'Предупреждение',
  error: 'Ошибка',
};

const TONE_ICON = {
  info: Info,
  success: CircleCheck,
  warning: TriangleAlert,
  error: CircleX,
} satisfies Record<FeedbackBannerTone, typeof Info>;

export const FeedbackBanner = ({
  tone = 'info',
  title,
  body,
  children,
  actions,
  onDismiss,
  dismissLabel = 'Закрыть уведомление',
  actionsLabel = 'Действия уведомления',
  className = '',
  ...htmlProps
}: FeedbackBannerProps) => {
  const headingId = useId();
  const Icon = TONE_ICON[tone];
  const role = tone === 'error' ? 'alert' : 'status';
  const content = body ?? children;

  return (
    <div
      {...htmlProps}
      className={`${styles.banner} ${styles[tone]} ${className}`.trim()}
      data-tone={tone}
      role={role}
      aria-live={role === 'alert' ? 'assertive' : 'polite'}
      aria-atomic="true"
      aria-labelledby={headingId}
    >
      <div className={styles.content}>
        <div className={styles.heading} id={headingId}>
          <span className={styles.toneLabel} data-feedback-tone-label>
            {TONE_COPY[tone]}:
          </span>
          {title && <span className={styles.title}>{title}</span>}
        </div>

        {content && <div className={styles.body}>{content}</div>}

        {actions && (
          <div className={styles.actions} role="group" aria-label={actionsLabel}>
            {actions}
          </div>
        )}
      </div>

      <span className={styles.icon} aria-hidden="true">
        <Icon size={20} strokeWidth={2} />
      </span>

      {onDismiss && (
        <button
          className={styles.dismiss}
          type="button"
          aria-label={dismissLabel}
          title={dismissLabel}
          onClick={onDismiss}
        >
          <X size={18} strokeWidth={2} aria-hidden="true" />
        </button>
      )}
    </div>
  );
};

export default FeedbackBanner;
