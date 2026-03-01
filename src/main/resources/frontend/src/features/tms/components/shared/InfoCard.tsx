import React, { ReactNode } from 'react';
import sharedStyles from '../../pages/styles/shared.module.css';

interface InfoCardProps {
  title: string;
  icon?: ReactNode;
  children: ReactNode;
  className?: string;
}

export const InfoCard: React.FC<InfoCardProps> = ({
  title,
  icon,
  children,
  className
}) => {
  return (
    <div className={`${sharedStyles['info-card']} ${className || ''}`}>
      <h4>
        {icon}
        {title}
      </h4>
      {children}
    </div>
  );
};
