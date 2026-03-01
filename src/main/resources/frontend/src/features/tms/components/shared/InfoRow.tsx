import React, { ReactNode } from 'react';
import sharedStyles from '../../pages/styles/shared.module.css';

interface InfoRowProps {
  icon?: ReactNode;
  label: string;
  value: string;
  subtitle?: string;
  className?: string;
}

export const InfoRow: React.FC<InfoRowProps> = ({
  icon,
  label,
  value,
  subtitle,
  className
}) => {
  return (
    <div className={`${sharedStyles['info-row']} ${className || ''}`}>
      {icon}
      <div>
        <label>{label}</label>
        <span>{value}</span>
        {subtitle && <small>{subtitle}</small>}
      </div>
    </div>
  );
};
