import React from 'react';
import styles from './FormGroup.module.css';

export interface FormGroupProps {
  /** Метка */
  label?: string;
  /** Обязательное поле */
  required?: boolean;
  /** Подсказка */
  hint?: string;
  /** Ошибка */
  error?: string;
  /** Дети */
  children: React.ReactNode;
}

/**
 * Молекула FormGroup - группа формы с меткой и подсказкой
 */
export const FormGroup: React.FC<FormGroupProps> = ({
  label,
  required = false,
  hint,
  error,
  children,
}) => {
  return (
    <div className={styles.formGroup}>
      {label && (
        <label className={styles.label}>
          {label}
          {required && <span className={styles.required}>*</span>}
        </label>
      )}
      {children}
      {hint && !error && <p className={styles.hint}>{hint}</p>}
      {error && <p className={styles.error}>{error}</p>}
    </div>
  );
};

export default FormGroup;