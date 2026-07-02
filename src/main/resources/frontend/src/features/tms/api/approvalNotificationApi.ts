import { api } from '../../../api';
import {
  Notification,
  PendingApproval,
} from '../types';

const BASE_URL = '/tms';

export const getPendingApprovals = async (): Promise<PendingApproval[]> => {
  const response = await api.get<PendingApproval[]>(`${BASE_URL}/approvals/pending`);
  return response.data;
};

export const getProjectPendingApprovals = async (projectId: string): Promise<PendingApproval[]> => {
  const response = await api.get<PendingApproval[]>(`${BASE_URL}/projects/${projectId}/approvals/pending`);
  return response.data;
};

export const approveRequest = async (approvalId: string, comments?: string): Promise<PendingApproval> => {
  const response = await api.post<PendingApproval>(`${BASE_URL}/approvals/${approvalId}/approve`, comments || '');
  return response.data;
};

export const rejectRequest = async (
  approvalId: string,
  rejectionReason: string
): Promise<PendingApproval> => {
  const response = await api.post<PendingApproval>(`${BASE_URL}/approvals/${approvalId}/reject`, rejectionReason);
  return response.data;
};

export const bulkApprove = async (
  approvalIds: string[],
  comments?: string
): Promise<number> => {
  const response = await api.post<number>(`${BASE_URL}/approvals/bulk-approve`, {
    approvalIds,
    comments
  });
  return response.data;
};

export const getNotifications = async (): Promise<Notification[]> => {
  const response = await api.get<Notification[]>(`${BASE_URL}/notifications`);
  return response.data;
};

export const getUnreadNotifications = async (): Promise<Notification[]> => {
  const response = await api.get<Notification[]>(`${BASE_URL}/notifications/unread`);
  return response.data;
};

export const countUnreadNotifications = async (): Promise<number> => {
  const response = await api.get<number>(`${BASE_URL}/notifications/unread/count`);
  return response.data;
};

export const markNotificationAsRead = async (notificationId: string): Promise<Notification> => {
  const response = await api.post<Notification>(`${BASE_URL}/notifications/${notificationId}/read`);
  return response.data;
};

export const markAllNotificationsAsRead = async (): Promise<number> => {
  const response = await api.post<number>(`${BASE_URL}/notifications/read-all`);
  return response.data;
};
