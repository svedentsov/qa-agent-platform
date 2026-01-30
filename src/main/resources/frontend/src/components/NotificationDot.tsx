import React from 'react';
import styles from './NotificationDot.module.css';

export const NotificationDot: React.FC = () => {
  return <span className={styles.notificationDot} aria-label="Новое сообщение"></span>;
};
