import React from 'react';
import { Loader2 } from 'lucide-react';
import sharedStyles from '../../pages/styles/shared.module.css';

export type ButtonVariant = 'primary' | 'secondary' | 'danger' | 'success' | 'ghost';
export type ButtonSize = 'small' | 'medium' | 'large';

export interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  size?: ButtonSize;
  loading?: boolean;
  icon?: React.ReactNode;
  iconPosition?: 'left' | 'right';
  fullWidth?: boolean;
}

export const Button: React.FC<ButtonProps> = ({
  children,
  variant = 'secondary',
  size = 'medium',
  loading = false,
  icon,
  iconPosition = 'left',
  fullWidth = false,
  disabled,
  className = '',
  ...props
}) => {
  const variantClass = variant === 'primary' 
    ? sharedStyles['btn-primary']
    : variant === 'danger'
    ? sharedStyles['btn-danger']
    : variant === 'success'
    ? sharedStyles['btn-success']
    : variant === 'ghost'
    ? sharedStyles['btn-icon']
    : sharedStyles['btn-secondary'];

  const sizeClass = size === 'small' 
    ? sharedStyles['btn-small']
    : size === 'large'
    ? sharedStyles['btn-large']
    : '';

  const widthClass = fullWidth ? sharedStyles['btn-full-width'] : '';

  return (
    <button
      className={`${sharedStyles.btn} ${variantClass} ${sizeClass} ${widthClass} ${className}`}
      disabled={disabled || loading}
      {...props}
    >
      {loading ? (
        <Loader2 className="animate-spin" size={size === 'small' ? 14 : 16} />
      ) : (
        icon && iconPosition === 'left' && icon
      )}
      {children}
      {!loading && icon && iconPosition === 'right' && icon}
    </button>
  );
};
