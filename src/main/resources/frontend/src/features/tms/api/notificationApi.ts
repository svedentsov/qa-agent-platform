import { Notification } from '../types';

const API_BASE = '/api/v1/tms';

// ==================== Notifications ====================

/**
 * Получить уведомления пользователя
 */
export const getNotifications = async (params?: {
  unreadOnly?: boolean;
  limit?: number;
  offset?: number;
}): Promise<Notification[]> => {
  const query = new URLSearchParams();
  if (params?.unreadOnly) query.set('unreadOnly', 'true');
  if (params?.limit) query.set('limit', String(params.limit));
  if (params?.offset) query.set('offset', String(params.offset));
  
  const response = await fetch(`${API_BASE}/notifications?${query.toString()}`);
  if (!response.ok) throw new Error('Не удалось загрузить уведомления');
  return response.json();
};

/**
 * Получить количество непрочитанных уведомлений
 */
export const getUnreadCount = async (): Promise<{ count: number }> => {
  const response = await fetch(`${API_BASE}/notifications/unread`);
  if (!response.ok) throw new Error('Не удалось загрузить количество непрочитанных уведомлений');
  return response.json();
};

/**
 * Пометить уведомление как прочитанное
 */
export const markAsRead = async (notificationId: string): Promise<void> => {
  const response = await fetch(`${API_BASE}/notifications/${notificationId}/read`, {
    method: 'PUT',
  });
  if (!response.ok) throw new Error('Не удалось отметить уведомление прочитанным');
};

/**
 * Пометить все уведомления как прочитанные
 */
export const markAllAsRead = async (): Promise<void> => {
  const response = await fetch(`${API_BASE}/notifications/read-all`, {
    method: 'PUT',
  });
  if (!response.ok) throw new Error('Не удалось отметить все уведомления прочитанными');
};

/**
 * Удалить уведомление
 */
export const deleteNotification = async (notificationId: string): Promise<void> => {
  const response = await fetch(`${API_BASE}/notifications/${notificationId}`, {
    method: 'DELETE',
  });
  if (!response.ok) throw new Error('Не удалось удалить уведомление');
};

/**
 * Получить SSE поток уведомлений
 */
export const getNotificationStream = (): EventSource => {
  return new EventSource(`${API_BASE}/notifications/stream`);
};
