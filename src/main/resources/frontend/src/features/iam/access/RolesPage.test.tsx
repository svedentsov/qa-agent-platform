import { QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { queryClient } from '../../../queryClient';
import { iamApi } from '../api/iamApi';
import type { IamPermissionItem, IamRoleSummary } from '../api/iamApiTypes';

const router = vi.hoisted(() => ({
  search: '?role=USER',
  navigate: vi.fn(),
}));

vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => router,
}));

import { RolesPage } from './RolesPage';

const ROLE: IamRoleSummary = {
  id: 'role-user',
  code: 'USER',
  name: 'Пользователь',
  description: 'Рабочая роль',
  system: true,
  defaultRole: true,
  editable: true,
  archived: false,
  permissions: ['IAM_SELF'],
  userCount: 4,
  securityVersion: 2,
  version: 3,
};

const permission = (
  code: string,
  name: string,
  overrides: Partial<IamPermissionItem> = {},
): IamPermissionItem => ({
  id: `permission-${code}`,
  code,
  category: 'Пользователи',
  name,
  description: `${name}: описание`,
  riskLevel: 'LOW',
  audience: 'HUMAN',
  grantPolicy: 'ASSIGNABLE',
  directGrantAllowed: true,
  displayOrder: 1,
  enabled: true,
  dependencies: [],
  ...overrides,
});

const CATALOG: IamPermissionItem[] = [
  permission('IAM_SELF', 'Личный профиль', { grantPolicy: 'BASELINE', directGrantAllowed: false }),
  permission('IAM_USERS_VIEW', 'Просмотр пользователей'),
  permission('IAM_USERS_EDIT', 'Редактирование пользователей', {
    riskLevel: 'HIGH',
    dependencies: ['IAM_USERS_VIEW'],
  }),
];

const renderPage = () => render(
  <QueryClientProvider client={queryClient}>
    <RolesPage canManage />
  </QueryClientProvider>,
);

describe('RolesPage access management', () => {
  beforeEach(() => {
    queryClient.clear();
    router.search = '?role=USER';
    router.navigate.mockReset();
    vi.spyOn(iamApi, 'listRoles').mockResolvedValue([ROLE]);
    vi.spyOn(iamApi, 'listPermissions').mockResolvedValue(CATALOG);
  });

  afterEach(() => {
    cleanup();
    queryClient.clear();
    vi.restoreAllMocks();
  });

  it('adds dependencies and requires an explicit high-risk confirmation before saving', async () => {
    const updatedRole = { ...ROLE, permissions: ['IAM_SELF', 'IAM_USERS_EDIT', 'IAM_USERS_VIEW'], version: 4 };
    const replace = vi.spyOn(iamApi, 'replaceRolePermissions').mockResolvedValue({
      role: updatedRole,
      affectedUsers: 4,
      sessionsInvalidated: true,
    });
    const user = userEvent.setup();
    renderPage();

    const editPermission = await screen.findByRole('checkbox', { name: /Редактирование пользователей/ });
    await user.click(editPermission);

    expect((screen.getByRole('checkbox', { name: /Просмотр пользователей/ }) as HTMLInputElement).checked).toBe(true);
    await user.type(screen.getByRole('textbox', { name: 'Причина изменения' }), 'Изменение обязанностей');
    await user.click(screen.getByRole('button', { name: 'Проверить и сохранить' }));

    const dialog = await screen.findByRole('dialog', { name: 'Влияние изменения роли' });
    const apply = within(dialog).getByRole('button', { name: 'Применить и отозвать сессии' });
    expect((apply as HTMLButtonElement).disabled).toBe(true);
    await user.click(within(dialog).getByRole('checkbox', { name: /Я понимаю влияние/ }));
    await user.click(apply);

    await waitFor(() => expect(replace).toHaveBeenCalledWith('role-user', {
      permissions: ['IAM_SELF', 'IAM_USERS_EDIT', 'IAM_USERS_VIEW'],
      version: 3,
      reason: 'Изменение обязанностей',
    }));
    expect(await screen.findByText(/Сессии 4 пользователей отозваны/)).not.toBeNull();
  });

  it('exposes a recoverable empty state for filters with no matches', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.type(await screen.findByRole('searchbox', { name: 'Например, управление аудитом' }), 'нет такого права');
    const heading = await screen.findByRole('heading', { name: 'Права не найдены' });
    const state = heading.closest('[role="status"]');
    if (!state) throw new Error('Empty filter state was not rendered');
    await user.click(within(state).getByRole('button', { name: 'Сбросить фильтры' }));
    expect(await screen.findByRole('checkbox', { name: /Просмотр пользователей/ })).not.toBeNull();
  });

  it('moves through the vertical role tabs with the keyboard', async () => {
    vi.mocked(iamApi.listRoles).mockResolvedValue([
      ROLE,
      {
        ...ROLE,
        id: 'role-auditor',
        code: 'AUDITOR',
        name: 'Аудитор',
        defaultRole: false,
        permissions: ['IAM_SELF', 'IAM_USERS_VIEW'],
      },
    ]);
    const user = userEvent.setup();
    renderPage();

    const currentTab = await screen.findByRole('tab', { name: /Пользователь/ });
    currentTab.focus();
    await user.keyboard('{ArrowDown}');

    expect(router.navigate).toHaveBeenCalledWith('/access?role=AUDITOR');
    expect(document.activeElement).toBe(screen.getByRole('tab', { name: /Аудитор/ }));
  });
});
