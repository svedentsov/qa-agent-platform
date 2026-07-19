import { QueryClient } from '@tanstack/react-query';

export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 1_000 * 60 * 5,
      refetchOnWindowFocus: false,
      placeholderData: (previousData: unknown) => previousData,
      gcTime: 1_000 * 60 * 30,
    },
  },
});
