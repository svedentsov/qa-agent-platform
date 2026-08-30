import { QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { queryClient } from '../../../queryClient';
import { useAuthStore } from '../../../state/useUserStore';
import { iamApi, IamApiError } from '../api/iamApi';
import type { IamRoleSummary, IamUserDetail } from '../api/iamApiTypes';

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

const USER_ROLE: IamRoleSummary = {
  id: 'role-user',
  code: 'USER',
  name: 'Пользователь',
  description: 'Рабочая роль',
  system: true,
  defaultRole: true,
  editable: true,
  archived: false,
  permissions: [],
  userCount: 10,
  securityVersion: 1,
  version: 1,
};

const ADMIN_ROLE: IamRoleSummary = {
  ...USER_ROLE,
  id: 'role-admin',
  code: 'ADMIN',
  name: 'Администратор',
  description: 'Полный доступ',
  defaultRole: false,
  editable: false,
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

  it('requires a confirmation before granting the ADMIN role and saves the audited access change', async () => {
    router.search = '?tab=access';
    const accessUser: IamUserDetail = {
      ...USER,
      roles: [{ id: USER_ROLE.id, code: USER_ROLE.code, name: USER_ROLE.name, source: 'SYSTEM' }],
    };
    vi.mocked(iamApi.getUser).mockResolvedValue(accessUser);
    vi.mocked(iamApi.listRoles).mockResolvedValue([USER_ROLE, ADMIN_ROLE]);
    const replace = vi.spyOn(iamApi, 'replaceUserAccess').mockResolvedValue({
      ...accessUser,
      roles: [
        ...accessUser.roles,
        { id: ADMIN_ROLE.id, code: ADMIN_ROLE.code, name: ADMIN_ROLE.name, source: 'SYSTEM' },
      ],
      version: 4,
    });
    const user = userEvent.setup();
    renderPage();

    await user.click(await screen.findByRole('checkbox', { name: 'Роль Администратор ADMIN' }));
    await user.type(screen.getByRole('textbox', { name: 'Причина изменения' }), 'Согласовано с владельцем системы');
    await user.click(screen.getByRole('button', { name: 'Сохранить доступ' }));

    const dialog = await screen.findByRole('dialog', { name: 'Изменить роль ADMIN?' });
    await user.click(within(dialog).getByRole('button', { name: 'Подтвердить изменение' }));

    await waitFor(() => expect(replace).toHaveBeenCalledWith('user-42', {
      roleIds: ['role-user', 'role-admin'],
      directPermissions: [],
      version: 3,
      reason: 'Согласовано с владельцем системы',
      confirmed: true,
    }));
  });
});
