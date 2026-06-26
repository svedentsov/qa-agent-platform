import React, { memo, useRef, useEffect } from 'react';
import styles from './NavigationItemRenameForm.module.css';

export interface NavigationItemRenameFormProps {
  value: string;
  onChange: (value: string) => void;
  onSubmit: () => void;
  onCancel: () => void;
  className?: string;
}

export const NavigationItemRenameForm: React.FC<NavigationItemRenameFormProps> = memo(({
  value,
  onChange,
  onSubmit,
  onCancel,
  className,
}) => {
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (inputRef.current) {
      inputRef.current.focus();
      inputRef.current.select();
    }
  }, []);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    onSubmit();
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      onCancel();
    }
  };

  return (
    <form onSubmit={handleSubmit} className={`${styles.form} ${className || ''}`}>
      <input
        ref={inputRef}
        type="text"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        onBlur={onSubmit}
        onKeyDown={handleKeyDown}
        onClick={(e) => e.stopPropagation()}
        className={styles.input}
        aria-label="Новое имя"
      />
    </form>
  );
});

NavigationItemRenameForm.displayName = 'NavigationItemRenameForm';

export default NavigationItemRenameForm;
