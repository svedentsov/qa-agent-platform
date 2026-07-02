import { useState, useEffect, useCallback } from 'react';
import { Notification } from '../types';
import {
  getNotifications,
  getUnreadNotifications,
  countUnreadNotifications,
  markNotificationAsRead,
  markAllNotificationsAsRead
} from '../api/testCaseApi';

interface UseNotificationsOptions {
  autoRefresh?: boolean;
  refreshInterval?: number;
  initialFetch?: boolean;
}

interface UseNotificationsReturn {
  notifications: Notification[];
  unreadNotifications: Notification[];
  unreadCount: number;
  isLoading: boolean;
  error: Error | null;
  fetchNotifications: () => Promise<void>;
  fetchUnreadCount: () => Promise<void>;
  markAsRead: (notificationId: string) => Promise<void>;
  markAllAsRead: () => Promise<void>;
  refresh: () => Promise<void>;
}

/**
 * Хук для работы с уведомлениями пользователя.
 */
export const useNotifications = (options: UseNotificationsOptions = {}): UseNotificationsReturn => {
  const {
    autoRefresh = false,
    refreshInterval = 30000, // 30 секунд
    initialFetch = true
  } = options;

  const [notifications, setNotifications] = useState<Notification[]>([]);
  const [unreadNotifications, setUnreadNotifications] = useState<Notification[]>([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<Error | null>(null);

  const fetchNotifications = useCallback(async () => {
    try {
      setIsLoading(true);
      setError(null);
      const data = await getNotifications();
      setNotifications(data);
    } catch (e) {
      setError(e instanceof Error ? e : new Error('Не удалось загрузить уведомления'));
    } finally {
      setIsLoading(false);
    }
  }, []);

  const fetchUnreadCount = useCallback(async () => {
    try {
      const count = await countUnreadNotifications();
      setUnreadCount(count);
    } catch (e) {
      console.error('Не удалось загрузить количество непрочитанных уведомлений:', e);
    }
  }, []);

  const fetchUnreadNotifications = useCallback(async () => {
    try {
      const data = await getUnreadNotifications();
      setUnreadNotifications(data);
    } catch (e) {
      console.error('Не удалось загрузить непрочитанные уведомления:', e);
    }
  }, []);

  const markAsRead = useCallback(async (notificationId: string) => {
    try {
      await markNotificationAsRead(notificationId);
      
      // Обновляем локальное состояние
      setNotifications(prev =>
        prev.map(n =>
          n.id === notificationId
            ? { ...n, isRead: true, readAt: new Date().toISOString() }
            : n
        )
      );
      
      setUnreadNotifications(prev =>
        prev.filter(n => n.id !== notificationId)
      );
      
      setUnreadCount(prev => Math.max(0, prev - 1));
    } catch (e) {
      setError(e instanceof Error ? e : new Error('Не удалось отметить уведомление прочитанным'));
    }
  }, []);

  const markAllAsRead = useCallback(async () => {
    try {
      const count = await markAllNotificationsAsRead();
      
      // Обновляем локальное состояние
      const now = new Date().toISOString();
      setNotifications(prev =>
        prev.map(n => ({ ...n, isRead: true, readAt: now }))
      );
      
      setUnreadNotifications([]);
      setUnreadCount(0);
    } catch (e) {
      setError(e instanceof Error ? e : new Error('Не удалось отметить все уведомления прочитанными'));
    }
  }, []);

  const refresh = useCallback(async () => {
    await Promise.all([
      fetchNotifications(),
      fetchUnreadNotifications(),
      fetchUnreadCount()
    ]);
  }, [fetchNotifications, fetchUnreadNotifications, fetchUnreadCount]);

  // Начальная загрузка
  useEffect(() => {
    if (initialFetch) {
      refresh();
    }
  }, [initialFetch, refresh]);

  // Автообновление
  useEffect(() => {
    if (!autoRefresh) return;

    const interval = setInterval(() => {
      fetchUnreadCount();
    }, refreshInterval);

    return () => clearInterval(interval);
  }, [autoRefresh, refreshInterval, fetchUnreadCount]);

  return {
    notifications,
    unreadNotifications,
    unreadCount,
    isLoading,
    error,
    fetchNotifications,
    fetchUnreadCount,
    markAsRead,
    markAllAsRead,
    refresh
  };
};

export default useNotifications;
