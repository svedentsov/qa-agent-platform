import React from 'react';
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
export const Input: React.FC<InputProps> = ({
  inputSize = 'medium',
  error = false,
  fullWidth = true,
  className = '',
  ...props
}) => {
  const classNames = [
    styles.input,
    styles[`input${inputSize.charAt(0).toUpperCase() + inputSize.slice(1)}`],
    error && styles.inputError,
    fullWidth && styles.inputFullWidth,
    className,
  ].filter(Boolean).join(' ');

  return <input className={classNames} {...props} />;
};

export default Input;