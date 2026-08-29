import { Fragment, type ReactNode } from 'react';
import toast, {
  resolveValue,
  useToaster,
  type Toast,
  type ToastPosition,
} from 'react-hot-toast';
import { CircleCheck, CircleX, Info, LoaderCircle, X } from 'lucide-react';
import styles from './CspHotToaster.module.css';

const positions: Array<{ position: ToastPosition; className: string }> = [
  { position: 'top-left', className: styles.topLeft },
  { position: 'top-center', className: styles.topCenter },
  { position: 'top-right', className: styles.topRight },
  { position: 'bottom-left', className: styles.bottomLeft },
  { position: 'bottom-center', className: styles.bottomCenter },
  { position: 'bottom-right', className: styles.bottomRight },
];

const defaultPosition: ToastPosition = 'bottom-right';

const defaultIcon = (item: Toast): ReactNode => {
  if (item.type === 'success') return <CircleCheck aria-hidden="true" size={20} />;
  if (item.type === 'error') return <CircleX aria-hidden="true" size={20} />;
  if (item.type === 'loading') return <LoaderCircle aria-hidden="true" size={20} />;
  return <Info aria-hidden="true" size={20} />;
};

const ToastItem = ({ item }: { item: Toast }) => (
  <div
    {...item.ariaProps}
    className={[
      styles.toast,
      styles[item.type],
      item.visible ? styles.visible : '',
      item.className ?? '',
    ].filter(Boolean).join(' ')}
    data-toast-id={item.id}
  >
    <span className={styles.icon} aria-hidden="true">
      {item.icon ?? defaultIcon(item)}
    </span>
    <div className={styles.message}>{resolveValue(item.message, item)}</div>
    <button
      type="button"
      className={styles.dismiss}
      aria-label="Закрыть уведомление"
      onClick={() => toast.dismiss(item.id)}
    >
      <X aria-hidden="true" size={18} />
    </button>
  </div>
);

export const CspHotToaster = () => {
  const { toasts, handlers } = useToaster();

  return (
    <>
      {positions.map(({ position, className }) => {
        const positionedToasts = toasts.filter(
          (item) => (item.position ?? defaultPosition) === position,
        );
        if (positionedToasts.length === 0) return <Fragment key={position} />;
        return (
          <div
            key={position}
            className={`${styles.viewport} ${className}`}
            onMouseEnter={handlers.startPause}
            onMouseLeave={handlers.endPause}
          >
            {positionedToasts.map((item) => <ToastItem key={item.id} item={item} />)}
          </div>
        );
      })}
    </>
  );
};
