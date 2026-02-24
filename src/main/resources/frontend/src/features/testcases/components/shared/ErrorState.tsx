import React from 'react';
import { AlertTriangle } from 'lucide-react';
import { Button } from '../../../../components/elements';
import sharedStyles from '../../pages/styles/shared.module.css';

interface ErrorStateProps {
  message: string;
  onRetry?: () => void;
  retryLabel?: string;
  className?: string;
}

export const ErrorState: React.FC<ErrorStateProps> = ({
  message,
  onRetry,
  retryLabel = 'Повторить',
  className
}) => {
  return (
    <div className={`${sharedStyles['error-container']} ${className || ''}`}>
      <AlertTriangle size={48} />
      <p>{message}</p>
      {onRetry && (
        <Button variant="primary" onClick={onRetry}>
          {retryLabel}
        </Button>
      )}
    </div>
  );
};
