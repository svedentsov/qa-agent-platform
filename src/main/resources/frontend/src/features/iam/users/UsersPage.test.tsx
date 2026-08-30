import { QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { queryClient } from '../../../queryClient';
import { useAuthStore } from '../../../state/useUserStore';
import { iamApi } from '../api/iamApi';
import type { CreatedIamUser, IamUserPage, IamUserSummary } from '../api/iamApiTypes';

const router = vi.hoisted(() => ({
  search: '',
  navigate: vi.fn(),
}));

vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => router,
}));

import { UsersPage } from './UsersPage';

const USER: IamUserSummary = {
  id: 'user-42',
  username: 'demo-operator',
  displayName: 'Demo Operator',
  email: 'demo-operator@example.invalid',
  status: 'ACTIVE',
  mustChangePassword: false,
  roles: ['USER'],
  directPermissionCount: 0,
  effectivePermissionCount: 1,
  lastLoginAt: null,
  lastActivityAt: null,
  version: 7,
};

const PAGE: IamUserPage = {
  items: [USER],
  page: 0,
  size: 25,
  totalElements: 1,
  totalPages: 1,
};

const CREATED: CreatedIamUser = {
  user: {
    ...USER,
    id: 'user-43',
    username: 'new-user',
    displayName: 'Новый пользователь',
    roles: [],
    directPermissions: [],
    effectivePermissions: [],
    version: 0,
  },
  temporaryPassword: 'temporary-secret',
  expiresAt: '2030-01-01T00:00:00Z',
};

const renderPage = () => render(
  <QueryClientProvider client={queryClient}>
    <UsersPage canManage />
  </QueryClientProvider>,
);

describe('UsersPage account management', () => {
  beforeEach(() => {
    queryClient.clear();
    router.search = '';
    router.navigate.mockReset();
    vi.spyOn(iamApi, 'listUsers').mockResolvedValue(PAGE);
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

  it('creates a user and shows the one-time credential', async () => {
    const createUser = vi.spyOn(iamApi, 'createUser').mockResolvedValue(CREATED);
    const user = userEvent.setup();
    renderPage();

    await screen.findByText('Demo Operator');
    await user.click(screen.getByRole('button', { name: 'Создать пользователя' }));

    const dialog = await screen.findByRole('dialog', { name: 'Новый пользователь' });
    await user.type(within(dialog).getByRole('textbox', { name: 'Имя' }), 'Новый пользователь');
    await user.type(within(dialog).getByRole('textbox', { name: 'Логин' }), 'new-user');
    await user.type(within(dialog).getByRole('textbox', { name: 'Email' }), 'new-user@example.invalid');
    await user.type(within(dialog).getByRole('textbox', { name: 'Причина' }), 'Новый сотрудник');
    await user.click(within(dialog).getByRole('button', { name: 'Создать' }));

    await waitFor(() => expect(createUser).toHaveBeenCalledWith({
      displayName: 'Новый пользователь',
      username: 'new-user',
      email: 'new-user@example.invalid',
      reason: 'Новый сотрудник',
    }));
    expect(await screen.findByText('temporary-secret')).not.toBeNull();
  });

  it('requires a reason and deletes the selected user by version', async () => {
    const deleteUser = vi.spyOn(iamApi, 'deleteUser').mockResolvedValue(undefined);
    const user = userEvent.setup();
    renderPage();

    await user.click(await screen.findByRole('button', {
      name: 'Действия для пользователя Demo Operator',
    }));
    expect(screen.getByText('demo-operator@example.invalid')).not.toBeNull();
    expect(screen.getByRole('table', { name: 'Список пользователей' })).not.toBeNull();
    await user.click(await screen.findByRole('menuitem', { name: 'Удалить пользователя' }));

    const dialog = await screen.findByRole('dialog', { name: 'Удалить Demo Operator?' });
    const submit = within(dialog).getByRole('button', { name: 'Удалить' });
    expect((submit as HTMLButtonElement).disabled).toBe(true);

    await user.type(
      within(dialog).getByRole('textbox', { name: 'Причина удаления' }),
      'Сотрудник покинул компанию',
    );
    await user.click(submit);

    await waitFor(() => expect(deleteUser).toHaveBeenCalledWith('user-42', {
      version: 7,
      reason: 'Сотрудник покинул компанию',
    }));
  });

  it('closes the row actions menu with Escape and restores focus to its trigger', async () => {
    const user = userEvent.setup();
    renderPage();

    const trigger = await screen.findByRole('button', {
      name: 'Действия для пользователя Demo Operator',
    });
    await user.click(trigger);
    expect(await screen.findByRole('menu', { name: 'Действия для пользователя Demo Operator' })).not.toBeNull();

    await user.keyboard('{Escape}');

    await waitFor(() => expect(screen.queryByRole('menu')).toBeNull());
    expect(document.activeElement).toBe(trigger);
  });
});
