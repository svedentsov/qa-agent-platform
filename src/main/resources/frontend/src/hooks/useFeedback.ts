import { useMutation } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../api';

export function useFeedback() {
  return useMutation({
    mutationFn: api.sendFeedback,
    onSuccess: () => {},
    onError: (error: Error) => {
      toast.error(`Ошибка при отправке отзыва: ${error.message}`);
    },
  });
}
