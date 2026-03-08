import React from 'react';
import styles from './Badge.module.css';

export type BadgeVariant = 'default' | 'primary' | 'success' | 'warning' | 'danger' | 'info';

export interface BadgeProps {
  children: React.ReactNode;
  variant?: BadgeVariant;
  size?: 'sm' | 'md';
  className?: string;
}

const variantColors: Record<BadgeVariant, string> = {
  default: 'var(--secondary)',
  primary: 'var(--primary)',
  success: '#22c55e',
  warning: '#f59e0b',
  danger: '#ef4444',
  info: '#3b82f6',
};

export const Badge: React.FC<BadgeProps> = ({
  children,
  variant = 'default',
  size = 'sm',
  className = '',
}) => {
  const sizeClass = size === 'md' ? styles.md : styles.sm;

  return (
    <span
      className={`${styles.badge} ${sizeClass} ${className}`}
      style={{ backgroundColor: `hsl(${variantColors[variant]})` }}
    >
      {children}
    </span>
  );
};

export default Badge;