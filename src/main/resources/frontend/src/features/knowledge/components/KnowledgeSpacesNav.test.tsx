import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ComponentProps } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { KnowledgeSpacesNav } from './KnowledgeSpacesNav';
import type { KnowledgeSpace } from '../types/space.types';
import * as api from '../api/spaceApi';

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../api/spaceApi', () => ({
  getSpaces: vi.fn(),
  createSpace: vi.fn(),
  updateSpace: vi.fn(),
  deleteSpace: vi.fn(),
  archiveSpace: vi.fn(),
  unarchiveSpace: vi.fn(),
}));

const makeSpace = (overrides: Partial<KnowledgeSpace>): KnowledgeSpace => ({
  id: 'space-1',
  name: 'API',
  description: '',
  status: 'ACTIVE',
  sortOrder: 0,
  createdBy: 'test',
  createdAt: '2026-06-06T00:00:00Z',
  updatedAt: '2026-06-06T00:00:00Z',
  totalItems: 0,
  ...overrides,
});

const renderNav = (overrides: Partial<ComponentProps<typeof KnowledgeSpacesNav>> = {}) => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });

  const props: ComponentProps<typeof KnowledgeSpacesNav> = {
    currentSpaceId: null,
    onSelectSpace: vi.fn(),
    ...overrides,
  };

  render(
    <QueryClientProvider client={queryClient}>
      <KnowledgeSpacesNav {...props} />
    </QueryClientProvider>
  );

  return props;
};

describe('KnowledgeSpacesNav', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('keeps empty current space as the all-items view after spaces load', async () => {
    const onSelectSpace = vi.fn();
    vi.mocked(api.getSpaces).mockResolvedValue([
      makeSpace({ id: 'space-1', name: 'API' }),
      makeSpace({ id: 'space-2', name: 'Product' }),
    ]);

    renderNav({ currentSpaceId: null, onSelectSpace });

    await screen.findByRole('button', { name: 'API' });
    await waitFor(() => {
      expect(api.getSpaces).toHaveBeenCalled();
    });

    expect(onSelectSpace).not.toHaveBeenCalled();
  });

  it('does not render a fallback Home space when no spaces exist', async () => {
    vi.mocked(api.getSpaces).mockResolvedValue([]);

    renderNav({ currentSpaceId: null });

    await waitFor(() => {
      expect(api.getSpaces).toHaveBeenCalled();
    });

    expect(screen.queryByRole('button', { name: 'Home' })).toBeNull();
  });

  it('selects a space when its tab is clicked', async () => {
    const user = userEvent.setup();
    const onSelectSpace = vi.fn();
    vi.mocked(api.getSpaces).mockResolvedValue([
      makeSpace({ id: 'space-1', name: 'API' }),
      makeSpace({ id: 'space-2', name: 'Product' }),
    ]);

    renderNav({ currentSpaceId: null, onSelectSpace });

    await user.click(await screen.findByRole('button', { name: 'Product' }));

    expect(onSelectSpace).toHaveBeenCalledWith('space-2');
  });
});
