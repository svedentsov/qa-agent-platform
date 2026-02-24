import React, { useState } from 'react';
import { Notification, NotificationType, NotificationSeverity } from '../types';
import { useNotifications } from '../hooks/useNotifications';
import { Heading } from '../../../components/elements';
import styles from './NotificationCenter.module.css';

interface NotificationCenterProps {
  onNavigateToEntity?: (entityType: string, entityId: string) => void;
}

export const NotificationCenter: React.FC<NotificationCenterProps> = ({
  onNavigateToEntity
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const {
    notifications,
    unreadCount,
    isLoading,
    markAsRead,
    markAllAsRead
  } = useNotifications({ autoRefresh: true });

  const getTypeIcon = (type: NotificationType): string => {
    switch (type) {
      case 'SUCCESS': return '✓';
      case 'ERROR': return '✕';
      case 'WARNING': return '⚠';
      case 'INFO': return 'ℹ';
      case 'APPROVAL_REQUIRED': return '⏳';
      case 'APPROVAL_GRANTED': return '✓';
      case 'APPROVAL_REJECTED': return '✕';
      case 'PIPELINE_COMPLETED': return '🎉';
      case 'PIPELINE_FAILED': return '💥';
      case 'SYSTEM': return '⚙';
      default: return '📌';
    }
  };

  const getSeverityClass = (severity: NotificationSeverity): string => {
    switch (severity) {
      case 'SUCCESS': return styles.success;
      case 'ERROR': return styles.error;
      case 'WARNING': return styles.warning;
      case 'INFO': return styles.info;
      default: return '';
    }
  };

  const formatTime = (dateStr: string): string => {
    const date = new Date(dateStr);
    const now = new Date();
    const diffMs = now.getTime() - date.getTime();
    const diffMins = Math.floor(diffMs / 60000);
    const diffHours = Math.floor(diffMs / 3600000);
    const diffDays = Math.floor(diffMs / 86400000);

    if (diffMins < 1) return 'Только что';
    if (diffMins < 60) return `${diffMins} мин назад`;
    if (diffHours < 24) return `${diffHours} ч назад`;
    if (diffDays < 7) return `${diffDays} дн назад`;
    return date.toLocaleDateString('ru-RU');
  };

  const handleNotificationClick = async (notification: Notification) => {
    if (!notification.isRead) {
      await markAsRead(notification.id);
    }

    if (notification.relatedEntityType && notification.relatedEntityId) {
      onNavigateToEntity?.(notification.relatedEntityType, notification.relatedEntityId);
    }

    setIsOpen(false);
  };

  const handleMarkAllRead = async () => {
    await markAllAsRead();
  };

  return (
    <div className={styles.container}>
      <button
        className={styles.bellButton}
        onClick={() => setIsOpen(!isOpen)}
        title="Уведомления"
      >
        <span className={styles.bellIcon}>🔔</span>
        {unreadCount > 0 && (
          <span className={styles.badge}>
            {unreadCount > 99 ? '99+' : unreadCount}
          </span>
        )}
      </button>

      {isOpen && (
        <>
          <div 
            className={styles.backdrop}
            onClick={() => setIsOpen(false)}
          />
          <div className={styles.dropdown}>
            <div className={styles.header}>
              <Heading level={3}>Уведомления</Heading>
              {unreadCount > 0 && (
                <button 
                  className={styles.markAllButton}
                  onClick={handleMarkAllRead}
                >
                  Прочитать все
                </button>
              )}
            </div>

            <div className={styles.list}>
              {isLoading ? (
                <div className={styles.loading}>Загрузка...</div>
              ) : notifications.length === 0 ? (
                <div className={styles.empty}>
                  <span className={styles.emptyIcon}>📭</span>
                  <span>Нет уведомлений</span>
                </div>
              ) : (
                notifications.map(notification => (
                  <div
                    key={notification.id}
                    className={`${styles.item} ${!notification.isRead ? styles.unread : ''}`}
                    onClick={() => handleNotificationClick(notification)}
                  >
                    <div className={`${styles.icon} ${getSeverityClass(notification.severity)}`}>
                      {getTypeIcon(notification.type)}
                    </div>
                    <div className={styles.content}>
                      <div className={styles.title}>{notification.title}</div>
                      {notification.message && (
                        <div className={styles.message}>{notification.message}</div>
                      )}
                      <div className={styles.time}>{formatTime(notification.createdAt)}</div>
                    </div>
                    {!notification.isRead && (
                      <div className={styles.unreadDot} />
                    )}
                  </div>
                ))
              )}
            </div>

            {notifications.length > 0 && (
              <div className={styles.footer}>
                <button 
                  className={styles.viewAllButton}
                  onClick={() => setIsOpen(false)}
                >
                  Закрыть
                </button>
              </div>
            )}
          </div>
        </>
      )}
    </div>
  );
};

export default NotificationCenter;