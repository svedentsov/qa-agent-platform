import React, { useState, useEffect } from 'react';
import { agentCollaborationApi } from '../api/agentCollaborationApi';
import {
  AgentNotification,
  NotificationTypeLabels,
  NotificationStatusLabels,
} from '../types';
import { Heading } from '../../../components/elements';

interface AgentNotificationsPanelProps {
  agentName: string;
  maxItems?: number;
  onNotificationClick?: (notification: AgentNotification) => void;
}

export const AgentNotificationsPanel: React.FC<AgentNotificationsPanelProps> = ({ 
  agentName,
  maxItems = 10,
  onNotificationClick 
}) => {
  const [notifications, setNotifications] = useState<AgentNotification[]>([]);
  const [loading, setLoading] = useState(true);
  const [filter, setFilter] = useState<'all' | 'PENDING' | 'READ' | 'ACKNOWLEDGED'>('all');

  useEffect(() => {
    loadNotifications();
  }, [agentName, filter]);

  const loadNotifications = async () => {
    try {
      setLoading(true);
      const status = filter === 'all' ? undefined : filter;
      const data = await agentCollaborationApi.getAgentNotifications(agentName, status);
      setNotifications(data.slice(0, maxItems));
    } catch (err) {
      console.error('Не удалось загрузить уведомления:', err);
    } finally {
      setLoading(false);
    }
  };

  const handleMarkAsRead = async (id: string) => {
    try {
      await agentCollaborationApi.markNotificationAsRead(id);
      loadNotifications();
    } catch (err) {
      console.error('Не удалось отметить уведомление прочитанным:', err);
    }
  };

  const handleAcknowledge = async (id: string) => {
    try {
      await agentCollaborationApi.acknowledgeNotification(id);
      loadNotifications();
    } catch (err) {
      console.error('Не удалось подтвердить уведомление:', err);
    }
  };

  const getUnreadCount = () => notifications.filter(n => n.status === 'PENDING').length;

  if (loading) {
    return (
      <div className="notifications-panel loading">
        <div className="spinner"></div>
        <p>Загрузка уведомлений...</p>
      </div>
    );
  }

  return (
    <div className="notifications-panel">
      <div className="panel-header">
        <Heading level={3}>Уведомления агента: {agentName}</Heading>
        <span className="unread-badge" title="Непрочитанных">
          {getUnreadCount()}
        </span>
      </div>

      <div className="filter-tabs">
        <button 
          className={`filter-tab ${filter === 'all' ? 'active' : ''}`}
          onClick={() => setFilter('all')}
        >
          Все
        </button>
        <button 
          className={`filter-tab ${filter === 'PENDING' ? 'active' : ''}`}
          onClick={() => setFilter('PENDING')}
        >
          Новые
        </button>
        <button 
          className={`filter-tab ${filter === 'READ' ? 'active' : ''}`}
          onClick={() => setFilter('READ')}
        >
          Прочитано
        </button>
        <button 
          className={`filter-tab ${filter === 'ACKNOWLEDGED' ? 'active' : ''}`}
          onClick={() => setFilter('ACKNOWLEDGED')}
        >
          Подтверждено
        </button>
      </div>

      <div className="notifications-list">
        {notifications.length > 0 ? (
          notifications.map((notification) => {
            const notificationType = notification.notificationType;

            return (
            <div 
              key={notification.id} 
              className={`notification-card ${notification.status.toLowerCase()}`}
              onClick={() => onNotificationClick?.(notification)}
            >
              <div className="notification-header">
                <span className={`notification-type ${notificationType.toLowerCase()}`}>
                  {NotificationTypeLabels[notificationType as keyof typeof NotificationTypeLabels] || notificationType}
                </span>
                <span className={`notification-status ${notification.status.toLowerCase()}`}>
                  {NotificationStatusLabels[notification.status as keyof typeof NotificationStatusLabels] || notification.status}
                </span>
              </div>
              
              <div className="notification-body">
                <h4 className="notification-title">{notification.title}</h4>
                {notification.message && (
                  <p className="notification-message">{notification.message}</p>
                )}
              </div>

              <div className="notification-footer">
                <span className="notification-time">
                  {new Date(notification.createdAt).toLocaleString('ru-RU')}
                </span>
                <div className="notification-actions">
                  {notification.status === 'PENDING' && (
                    <>
                      <button 
                        onClick={(e) => {
                          e.stopPropagation();
                          handleMarkAsRead(notification.id);
                        }}
                        className="mark-read-btn"
                      >
                        Прочитано
                      </button>
                      <button 
                        onClick={(e) => {
                          e.stopPropagation();
                          handleAcknowledge(notification.id);
                        }}
                        className="acknowledge-btn"
                      >
                        Подтвердить
                      </button>
                    </>
                  )}
                  {notification.status === 'READ' && (
                    <button 
                      onClick={(e) => {
                        e.stopPropagation();
                        handleAcknowledge(notification.id);
                      }}
                      className="acknowledge-btn"
                    >
                      Подтвердить
                    </button>
                  )}
                </div>
              </div>

              {notification.actionUrl && (
                <a 
                  href={notification.actionUrl} 
                  className="notification-action-link"
                  onClick={(e) => e.stopPropagation()}
                >
                  Перейти →
                </a>
              )}
            </div>
          )})
        ) : (
          <div className="empty-state">
            <span className="empty-icon">🔔</span>
            <p>Нет уведомлений</p>
          </div>
        )}
      </div>

      <div className="panel-footer">
        <button onClick={loadNotifications} className="refresh-btn">
          Обновить
        </button>
      </div>
    </div>
  );
};

export default AgentNotificationsPanel;
