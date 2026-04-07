import React from 'react';
import styles from './Badge.module.css';

export type BadgeVariant = 'default' | 'primary' | 'success' | 'warning' | 'danger' | 'info' | 'neutral';

export type BadgeSize = 'small' | 'sm' | 'md';

export interface BadgeProps {
  children: React.ReactNode;
  variant?: BadgeVariant;
  size?: BadgeSize;
  className?: string;
  /** Прямая передача цвета (приоритет над variant) */
  color?: string;
}

const variantColors: Record<BadgeVariant, string> = {
  default: 'var(--secondary)',
  primary: 'var(--primary)',
  success: '#22c55e',
  warning: '#f59e0b',
  danger: '#ef4444',
  info: '#3b82f6',
  neutral: 'var(--text-muted)',
};

export const Badge: React.FC<BadgeProps> = ({
  children,
  variant = 'default',
  size = 'small',
  className = '',
  color,
}) => {
  const sizeClass = (size === 'md') ? styles.md : styles.sm;
  const backgroundColor = color || `hsl(${variantColors[variant]})`;

  return (
    <span
      className={`${styles.badge} ${sizeClass} ${className}`}
      style={{ backgroundColor, color: 'hsl(0, 0%, 20%)' }}
    >
      {children}
    </span>
  );
};

export default Badge;