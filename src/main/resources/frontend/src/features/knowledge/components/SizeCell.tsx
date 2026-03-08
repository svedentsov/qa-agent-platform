import React from 'react';
import { formatFileSize } from '../../../utils/formatters';

export interface SizeCellProps {
  size: number;
  className?: string;
}

export const SizeCell: React.FC<SizeCellProps> = ({
  size,
  className = '',
}) => {
  return (
    <div 
      className={className}
      style={{
        fontFamily: 'var(--font-family-mono)',
        fontSize: '0.8125rem',
        color: 'hsl(var(--muted-foreground))',
        justifyContent: 'flex-end',
        textAlign: 'right',
        width: '100%',
        display: 'flex',
        alignItems: 'center',
      }}
    >
      {formatFileSize(size)}
    </div>
  );
};

export default SizeCell;