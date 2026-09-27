import React from 'react';
import { cspClassName } from '../../security/cspDynamicStyles';
import { DetailsDrawer } from '../details-drawer';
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
  const toCssLength = (value: string | number) =>
    typeof value === 'number' ? `${value}px` : value;
  const panelStyle: Record<string, string> = {
    '--detail-panel-width': toCssLength(width),
    '--detail-panel-min-width': toCssLength(minWidth),
    '--detail-panel-max-width': toCssLength(maxWidth),
  };

  const classNames = [
    styles.detailPanel,
    animate && styles.detailPanelAnimated,
    className,
  ].filter(Boolean).join(' ');
  const hasHeader = Boolean(title || actions || onClose);
  const headerTitle = title || subtitle ? (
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
  ) : null;

  return (
    <DetailsDrawer
      open
      inline
      modalType="non-modal"
      semanticRole="complementary"
      ariaLabel={typeof title === 'string' ? title : undefined}
      title={headerTitle}
      headerActions={actions}
      showHeader={hasHeader}
      showCloseButton={Boolean(onClose)}
      closeLabel="Закрыть"
      headerClassName={styles.detailPanelHeader}
      headerActionsClassName={styles.detailPanelActions}
      closeButtonClassName={styles.closeButton}
      onOpenChange={(open) => { if (!open) onClose?.(); }}
      manageFocus={false}
      dismissOnEscape={false}
      drawerClassName={cspClassName(panelStyle, classNames)}
      id={id}
    >
      <div className={styles.detailPanelContent}>
        {children}
      </div>
    </DetailsDrawer>
  );
};

export default DetailPanel;
