import React from 'react';
import { cspClassName } from '../../security/cspDynamicStyles';
import { Heading } from '../elements';
import styles from './DetailPanel.module.css';

export interface DetailPanelProps {
  /** Дочерние элементы */
  children: React.ReactNode;
  /** Заголовок панели */
  title?: React.ReactNode;
  /** Подзаголовок */
  subtitle?: string;
  /** Действия в заголовке */
  actions?: React.ReactNode;
  /** Кнопка закрытия */
  onClose?: () => void;
  /** Ширина панели */
  width?: string | number;
  /** Минимальная ширина */
  minWidth?: string | number;
  /** Максимальная ширина */
  maxWidth?: string | number;
  /** Показывать анимацию появления */
  animate?: boolean;
  /** Дополнительные классы */
  className?: string;
  /** ID элемента */
  id?: string;
}

/**
 * Контейнер DetailPanel - боковая панель деталей
 * 
 * Использование:
 * <DetailPanel title="Детали" onClose={() => setSelected(null)}>
 *   <Content>...</Content>
 * </DetailPanel>
 */
export const DetailPanel: React.FC<DetailPanelProps> = ({
  children,
  title,
  subtitle,
  actions,
  onClose,
  width = '420px',
  minWidth = '320px',
  maxWidth = '50vw',
  animate = true,
  className = '',
  id,
}) => {
  const panelStyle: React.CSSProperties = {
    width: typeof width === 'number' ? `${width}px` : width,
    minWidth: typeof minWidth === 'number' ? `${minWidth}px` : minWidth,
    maxWidth: typeof maxWidth === 'number' ? `${maxWidth}px` : maxWidth,
  };

  const classNames = [
    styles.detailPanel,
    animate && styles.detailPanelAnimated,
    className,
  ].filter(Boolean).join(' ');

  return (
    <aside
      aria-label={typeof title === 'string' ? title : undefined}
      className={cspClassName(panelStyle, classNames)}
      id={id}
    >
      {(title || actions || onClose) && (
        <div className={styles.detailPanelHeader}>
          <div className={styles.detailPanelTitleWrapper}>
            {typeof title === 'string' ? (
              <Heading level={3} size="md" className={styles.detailPanelTitle}>
                {title}
              </Heading>
            ) : (
              title
            )}
            {subtitle && <span className={styles.detailPanelSubtitle}>{subtitle}</span>}
          </div>
          <div className={styles.detailPanelActions}>
            {actions}
            {onClose && (
              <button 
                className={styles.closeButton} 
                onClick={onClose}
                aria-label="Закрыть"
                data-button-height="auto"
                data-button-width="auto"
                type="button"
              >
                <svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                  <path d="M18 6L6 18M6 6l12 12" />
                </svg>
              </button>
            )}
          </div>
        </div>
      )}
      <div className={styles.detailPanelContent}>
        {children}
      </div>
    </aside>
  );
};

export default DetailPanel;
