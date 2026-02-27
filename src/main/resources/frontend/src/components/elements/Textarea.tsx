import React from 'react';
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
export const Textarea: React.FC<TextareaProps> = ({
  textareaSize = 'medium',
  error = false,
  autoResize = false,
  className = '',
  ...props
}) => {
  const classNames = [
    styles.textarea,
    styles[`textarea${textareaSize.charAt(0).toUpperCase() + textareaSize.slice(1)}`],
    error && styles.textareaError,
    autoResize && styles.textareaAutoResize,
    className,
  ].filter(Boolean).join(' ');

  return <textarea className={classNames} {...props} />;
};

export default Textarea;