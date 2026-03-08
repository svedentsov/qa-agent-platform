import React from 'react';
import styles from '../styles/Table.module.css';

export interface AuthorCellProps {
  author: string;
  className?: string;
}

export const AuthorCell: React.FC<AuthorCellProps> = ({
  author,
  className = '',
}) => {
  return (
    <span className={`${styles.authorCell} ${className}`} title={author}>
      {author}
    </span>
  );
};

export default AuthorCell;