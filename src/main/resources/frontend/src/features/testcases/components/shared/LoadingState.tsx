import React from 'react';
import { Loader2 } from 'lucide-react';
import sharedStyles from '@/features/testcases/pages/styles/shared.module.css';

interface LoadingStateProps {
  message?: string;
  className?: string;
}

export const LoadingState: React.FC<LoadingStateProps> = ({
  message = 'Загрузка...',
  className
}) => {
  return (
    <div className={`${sharedStyles.loading} ${className || ''}`}>
      <Loader2 className="animate-spin" size={32} />
      <span>{message}</span>
    </div>
  );
};
