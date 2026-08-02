import {
  QueryClient,
  QueryClientProvider,
  type QueryClientConfig,
} from '@tanstack/react-query';
import { render } from '@testing-library/react';
import React from 'react';
import { RouterProvider } from '../../hooks/useRouter';
import { createQueryClient } from '../../queryClient';

export const createPushQualityTestClient = (
  config: QueryClientConfig = {},
) => createQueryClient({
  ...config,
  defaultOptions: {
    ...config.defaultOptions,
    queries: {
      retry: false,
      ...config.defaultOptions?.queries,
    },
    mutations: {
      retry: false,
      ...config.defaultOptions?.mutations,
    },
  },
});

export const PushQualityTestProviders: React.FC<{
  children: React.ReactNode;
  client: QueryClient;
}> = ({ children, client }) => (
  <RouterProvider>
    <QueryClientProvider client={client}>
      {children}
    </QueryClientProvider>
  </RouterProvider>
);

export const renderPushQualityTest = (
  ui: React.ReactElement,
  client = createPushQualityTestClient(),
) => ({
  ...render(
    <PushQualityTestProviders client={client}>
      {ui}
    </PushQualityTestProviders>,
  ),
  queryClient: client,
});
