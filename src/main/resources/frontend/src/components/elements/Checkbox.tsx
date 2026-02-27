import React from 'react';
import styles from './Checkbox.module.css';

export interface CheckboxProps extends Omit<React.InputHTMLAttributes<HTMLInputElement>, 'type'> {
  /** Иконка */
  icon?: React.ReactNode;
}

/**
 * Элемент Checkbox - базовый чекбокс с опциональной иконкой
 */
export const Checkbox: React.FC<CheckboxProps> = ({
  children,
  icon,
  className = '',
  ...props
}) => {
  return (
    <label className={`${styles.checkboxLabel} ${className}`}>
      <input type="checkbox" className={styles.checkbox} {...props} />
      {icon && <span className={styles.checkboxIcon}>{icon}</span>}
      {children && <span className={styles.checkboxText}>{children}</span>}
    </label>
  );
};

export default Checkbox;