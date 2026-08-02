import {
  QueryClient,
  type QueryClientConfig,
} from '@tanstack/react-query';

const productionQueryDefaults = {
  staleTime: 1_000 * 60 * 5,
  refetchOnWindowFocus: false,
  placeholderData: (previousData: unknown) => previousData,
  gcTime: 1_000 * 60 * 30,
};

export const createQueryClient = (
  config: QueryClientConfig = {},
) => new QueryClient({
  ...config,
  defaultOptions: {
    ...config.defaultOptions,
    queries: {
      ...productionQueryDefaults,
      ...config.defaultOptions?.queries,
    },
  },
});

export const queryClient = createQueryClient();
