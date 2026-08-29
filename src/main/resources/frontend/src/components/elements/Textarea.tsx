import React, { forwardRef } from 'react';
import styles from './Textarea.module.css';

export type TextareaSize = 'small' | 'medium' | 'large';

export interface TextareaProps extends React.TextareaHTMLAttributes<HTMLTextAreaElement> {
  /** Размер */
  textareaSize?: TextareaSize;
  /** Ошибка */
  error?: boolean;
  /** Автоматическая высота */
  autoResize?: boolean;
}

/**
 * Элемент Textarea - базовое многострочное текстовое поле
 */
export const Textarea = forwardRef<HTMLTextAreaElement, TextareaProps>(({
  textareaSize = 'medium',
  error = false,
  autoResize = false,
  className = '',
  'aria-invalid': ariaInvalid,
  ...props
}, ref) => {
  const classNames = [
    styles.textarea,
    styles[`textarea${textareaSize.charAt(0).toUpperCase() + textareaSize.slice(1)}`],
    error && styles.textareaError,
    autoResize && styles.textareaAutoResize,
    className,
  ].filter(Boolean).join(' ');

  return (
    <textarea
      ref={ref}
      className={classNames}
      aria-invalid={error ? true : ariaInvalid}
      {...props}
    />
  );
});

Textarea.displayName = 'Textarea';

export default Textarea;
