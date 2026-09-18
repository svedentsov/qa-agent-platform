import {
  type FC,
  type ReactNode,
  type WheelEventHandler,
} from 'react';
import { ToggleGroupNav, type ToggleGroupNavProps } from './ToggleGroupNav';
import styles from '../styles/SectionNavigation.module.css';

export interface SectionNavigationProps extends Pick<
  ToggleGroupNavProps,
  | 'activeItemId'
  | 'ariaLabel'
  | 'contentRole'
  | 'indicator'
  | 'indicatorCacheKey'
  | 'indicatorMeasurement'
  | 'variant'
> {
  /** Навигационное содержимое: ссылки или ToggleGroup. */
  children: ReactNode;
  /** Альтернативное управление для узких экранов. */
  mobileNavigation?: ReactNode;
  /** Действия, расположенные в правом слоте строки. */
  actions?: ReactNode;
  /** Обработчик вертикальной прокрутки окружающего экранного контейнера. */
  onWheel?: WheelEventHandler<HTMLDivElement>;
  /** Отступ строки: page использует gutter, none — крайний layout. */
  inset?: 'page' | 'none';
  /** Compact: строка 48 px для вложенных панелей, с шагом отступов 8 px. */
  density?: 'default' | 'compact';
  /** Дополнительный класс корневого layout-контейнера. */
  className?: string;
  /** Data-атрибуты доменного экрана без привязки организма к конкретному маршруту. */
  dataAttributes?: Record<string, string | undefined>;
}

const joinClassNames = (...classNames: Array<string | false | null | undefined>) => (
  classNames.filter(Boolean).join(' ')
);

/**
 * Организм секционной навигации.
 *
 * Собирает атомарный ToggleHighlight, молекулу ToggleGroup и организм
 * ToggleGroupNav в одну строку с мобильным и action-слотами. Доменный экран
 * передаёт только содержимое и поведение, поэтому геометрия и responsive-
 * контракт остаются едиными для всех разделов приложения.
 */
export const SectionNavigation: FC<SectionNavigationProps> = ({
  children,
  mobileNavigation,
  actions,
  onWheel,
  inset = 'page',
  density = 'default',
  className,
  dataAttributes,
  activeItemId,
  ariaLabel,
  contentRole,
  indicator,
  indicatorCacheKey,
  indicatorMeasurement,
  variant,
}) => (
  <div
    {...dataAttributes}
    className={joinClassNames(
      styles.sectionNavigation,
      density === 'compact' && styles.sectionNavigationCompact,
      inset === 'none' && styles.sectionNavigationInsetNone,
      className,
    )}
    data-section-navigation="true"
    data-section-navigation-row="true"
    data-section-navigation-density={density}
    onWheel={onWheel}
  >
    <ToggleGroupNav
      activeItemId={activeItemId}
      ariaLabel={ariaLabel}
      className={styles.sectionNavigationDesktop}
      contentRole={contentRole}
      indicator={indicator}
      indicatorCacheKey={indicatorCacheKey}
      indicatorMeasurement={indicatorMeasurement}
      inset="none"
      variant={variant}
    >
      {children}
    </ToggleGroupNav>
    {mobileNavigation !== undefined && (
      <div
        className={styles.sectionNavigationMobile}
        data-mobile-section-navigation="true"
        data-section-navigation-mobile="true"
      >
        {mobileNavigation}
      </div>
    )}
    {actions !== undefined && actions !== null && (
      <div
        className={styles.sectionNavigationActions}
        data-section-navigation-actions="true"
      >
        {actions}
      </div>
    )}
  </div>
);

export default SectionNavigation;
