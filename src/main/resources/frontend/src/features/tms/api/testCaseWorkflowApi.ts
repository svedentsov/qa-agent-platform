import { api } from '../../../api';

const BASE_URL = '/tms';

export const getPendingReviews = async (): Promise<number> => {
  const response = await api.get<number>(`${BASE_URL}/pending-reviews`);
  return response.data;
};
