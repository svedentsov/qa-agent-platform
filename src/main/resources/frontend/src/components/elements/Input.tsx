import React, { forwardRef } from 'react';
import styles from './Input.module.css';

export type InputSize = 'small' | 'medium' | 'large';

export interface InputProps extends React.InputHTMLAttributes<HTMLInputElement> {
  /** Размер поля */
  inputSize?: InputSize;
  /** Ошибка */
  error?: boolean;
  /** Полная ширина */
  fullWidth?: boolean;
}

/**
 * Элемент Input - базовое текстовое поле
 */
export const Input = forwardRef<HTMLInputElement, InputProps>(({
  inputSize = 'medium',
  error = false,
  fullWidth = true,
  className = '',
  'aria-invalid': ariaInvalid,
  ...props
}, ref) => {
  const classNames = [
    styles.input,
    styles[`input${inputSize.charAt(0).toUpperCase() + inputSize.slice(1)}`],
    error && styles.inputError,
    fullWidth && styles.inputFullWidth,
    className,
  ].filter(Boolean).join(' ');

  return (
    <input
      ref={ref}
      className={classNames}
      aria-invalid={error ? true : ariaInvalid}
      {...props}
    />
  );
});

Input.displayName = 'Input';

export default Input;
