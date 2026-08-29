import React from 'react';
import styles from './NotificationDot.module.css';

export const NotificationDot: React.FC = () => {
  return <span className={styles.notificationDot} role="img" aria-label="Новое сообщение" />;
};
