import React from 'react';
import { formatFileSize } from '../../../utils/formatters';
import styles from '../../../components/table/styles/Table.module.css';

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
      className={`${styles.cell} ${className}`}
      style={{
        fontFamily: 'var(--font-family-mono)',
        fontSize: '0.8125rem',
        color: 'hsl(var(--muted-foreground))',
        justifyContent: 'flex-end',
        textAlign: 'right',
      }}
    >
      {formatFileSize(size)}
    </div>
  );
};

export default SizeCell;