import React, { forwardRef } from 'react';

import styles from './FloatingActionGroup.module.css';

export type FloatingActionGroupProps = React.HTMLAttributes<HTMLDivElement>;

/**
 * Общая плавающая панель компактных действий поверх контентного блока.
 * Видимость управляется контейнером-потребителем через hover/focus-within.
 */
export const FloatingActionGroup = forwardRef<HTMLDivElement, FloatingActionGroupProps>(({
  children,
  className = '',
  ...props
}, ref) => (
  <div
    {...props}
    ref={ref}
    className={[styles.group, className].filter(Boolean).join(' ')}
    data-floating-action-group="true"
  >
    {children}
  </div>
));

FloatingActionGroup.displayName = 'FloatingActionGroup';
