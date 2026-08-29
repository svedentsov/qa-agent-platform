import type { ReactNode } from 'react';
import toast, { type ToastOptions } from 'react-hot-toast';
import { Info, TriangleAlert } from 'lucide-react';
import styles from './platformToast.module.css';

export type PlatformToastIntent = 'success' | 'error' | 'warning' | 'info';

export interface PlatformToastOptions {
  body?: ReactNode;
  intent?: PlatformToastIntent;
  timeout?: number;
  actionLabel?: string;
  onAction?: () => void;
  position?: ToastOptions['position'];
}

const ToastContent = ({
  title,
  body,
  actionLabel,
  onAction,
  toastId,
}: PlatformToastOptions & { title: ReactNode; toastId: string }) => (
  <div className={styles.content}>
    <strong className={styles.title}>{title}</strong>
    {body ? <div className={styles.body}>{body}</div> : null}
    {actionLabel && onAction ? (
      <button
        type="button"
        className={styles.action}
        onClick={() => {
          onAction();
          toast.dismiss(toastId);
        }}
      >
        {actionLabel}
      </button>
    ) : null}
  </div>
);

export const notify = (title: ReactNode, options: PlatformToastOptions = {}): string => {
  const intent = options.intent ?? 'success';
  const toastOptions: ToastOptions = {
    duration: options.timeout ?? 5000,
    position: options.position ?? 'bottom-right',
    ariaProps: intent === 'error'
      ? { role: 'alert', 'aria-live': 'assertive' }
      : { role: 'status', 'aria-live': 'polite' },
  };
  const renderContent = (item: { id: string }) => (
    <ToastContent {...options} title={title} toastId={item.id} />
  );

  if (intent === 'error') return toast.error(renderContent, toastOptions);
  if (intent === 'success') return toast.success(renderContent, toastOptions);
  return toast.custom(renderContent, {
    ...toastOptions,
    icon: intent === 'warning'
      ? <TriangleAlert className={styles.warningIcon} aria-hidden="true" size={20} />
      : <Info className={styles.infoIcon} aria-hidden="true" size={20} />,
  });
};

export const platformToast = {
  notify,
  success: (title: ReactNode, options: Omit<PlatformToastOptions, 'intent'> = {}) => (
    notify(title, { ...options, intent: 'success' })
  ),
  error: (title: ReactNode, options: Omit<PlatformToastOptions, 'intent'> = {}) => (
    notify(title, { ...options, intent: 'error' })
  ),
  warning: (title: ReactNode, options: Omit<PlatformToastOptions, 'intent'> = {}) => (
    notify(title, { ...options, intent: 'warning' })
  ),
  info: (title: ReactNode, options: Omit<PlatformToastOptions, 'intent'> = {}) => (
    notify(title, { ...options, intent: 'info' })
  ),
  dismiss: toast.dismiss,
};

const platformToastContext = { notify };

/** Compatibility-shaped hook without a provider; CspHotToaster is the single root host. */
export const usePlatformToast = () => platformToastContext;
