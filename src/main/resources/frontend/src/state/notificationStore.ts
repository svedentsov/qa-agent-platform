import { create } from 'zustand';

interface NotificationState {
  notifications: Set<string>;
  addNotification: (sessionId: string) => void;
  clearNotification: (sessionId: string) => void;
}

export const useNotificationStore = create<NotificationState>((set) => ({
  notifications: new Set<string>(),
  addNotification: (sessionId) =>
    set((state) => ({
      notifications: new Set(state.notifications).add(sessionId),
    })),
  clearNotification: (sessionId) =>
    set((state) => {
      const newNotifications = new Set(state.notifications);
      newNotifications.delete(sessionId);
      return { notifications: newNotifications };
    }),
}));
