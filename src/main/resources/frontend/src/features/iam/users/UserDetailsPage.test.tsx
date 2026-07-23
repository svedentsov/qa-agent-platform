import { QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { queryClient } from '../../../queryClient';
import { useAuthStore } from '../../../state/useUserStore';
import { iamApi, IamApiError } from '../api/iamApi';
import type { IamUserDetail } from '../api/iamApiTypes';

const router = vi.hoisted(() => ({
  search: '?tab=security',
  navigate: vi.fn(),
}));

vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => router,
}));

import { UserDetailsPage } from './UserDetailsPage';

const USER: IamUserDetail = {
  id: 'user-42',
  username: 'demo-operator',
  displayName: 'Demo Operator',
  email: 'demo-operator@example.invalid',
  status: 'ACTIVE',
  mustChangePassword: false,
  roles: [],
  directPermissions: [],
  effectivePermissions: [],
  lastLoginAt: null,
  lastActivityAt: null,
  version: 3,
};

const renderPage = () => render(
  <QueryClientProvider client={queryClient}>
    <UserDetailsPage userId={USER.id} canManage />
  </QueryClientProvider>,
);

const throttleControls = async () => {
  const heading = await screen.findByRole('heading', { name: 'Сбросить защиту входа' });
  const card = heading.closest('article');
  if (!card) throw new Error('Login throttle card was not rendered');
  return {
    reason: within(card).getByRole('textbox', { name: 'Причина' }),
    submit: within(card).getByRole('button', { name: 'Сбросить блокировку' }),
  };
};

describe('UserDetailsPage login protection controls', () => {
  beforeEach(() => {
    queryClient.clear();
    router.search = '?tab=security';
    router.navigate.mockReset();
    vi.spyOn(iamApi, 'getUser').mockResolvedValue(USER);
    vi.spyOn(iamApi, 'listRoles').mockResolvedValue([]);
    vi.spyOn(iamApi, 'listPermissions').mockResolvedValue([]);
    useAuthStore.setState({
      user: {
        id: 'admin-1',
        username: 'security-admin',
        name: 'Security Admin',
        email: 'security-admin@example.invalid',
        initials: 'SA',
        roles: ['ADMIN'],
        permissions: ['IAM_USERS_MANAGE'],
      },
      status: 'authenticated',
      authIssue: null,
      isAuthenticated: true,
    });
  });

  afterEach(() => {
    cleanup();
    queryClient.clear();
    vi.restoreAllMocks();
  });

  it('requires an audit reason and sends the login rather than a user-id lookup', async () => {
    const reset = vi.spyOn(iamApi, 'resetLoginThrottle').mockResolvedValue(undefined);
    const user = userEvent.setup();
    renderPage();

    const controls = await throttleControls();
    expect((controls.submit as HTMLButtonElement).disabled).toBe(true);

    await user.type(controls.reason, '  Подтверждено обращением SUP-42  ');
    await user.click(controls.submit);

    await waitFor(() => expect(reset).toHaveBeenCalledWith(
      'demo-operator',
      'Подтверждено обращением SUP-42',
    ));
    expect(await screen.findByText(
      'Операция выполнена. Наличие предыдущей блокировки не раскрывается.',
    )).not.toBeNull();
  });

  it('opens reauthentication when the server requires a fresh administrator session', async () => {
    vi.spyOn(iamApi, 'resetLoginThrottle').mockRejectedValue(new IamApiError(
      403,
      'RECENT_AUTH_REQUIRED',
      'Recent authentication is required.',
    ));
    const user = userEvent.setup();
    renderPage();

    const controls = await throttleControls();
    await user.type(controls.reason, 'Подтверждено службой поддержки');
    await user.click(controls.submit);

    expect(await screen.findByRole('dialog', { name: 'Подтвердите действие' })).not.toBeNull();
    expect(screen.getByText(/сброс защиты входа пользователя/)).not.toBeNull();
  });
});
