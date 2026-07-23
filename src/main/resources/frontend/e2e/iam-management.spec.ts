import { expect, test } from '@playwright/test';
import type { Page } from '@playwright/test';
import type { IamUserDetail } from '../src/features/iam/api/iamApiTypes';

type IdentityMode = 'anonymous' | 'user' | 'admin';

const headers = { 'cache-control': 'no-store', 'content-type': 'application/json; charset=utf-8' };
const adminUserId = '00000000-0000-0000-0000-000000000010';
const managedUserId = '00000000-0000-0000-0000-000000000020';

const userRole = {
  id: '00000000-0000-0000-0000-000000000002',
  code: 'USER',
  name: 'Пользователь',
  description: 'Базовая роль',
  system: true,
  defaultRole: true,
  editable: true,
  archived: false,
  permissions: ['PLATFORM_USE'],
  userCount: 2,
  securityVersion: 1,
  version: 0,
};

const adminRole = {
  ...userRole,
  id: '00000000-0000-0000-0000-000000000001',
  code: 'ADMIN',
  name: 'Администратор',
  description: 'Полный доступ',
  defaultRole: false,
  editable: false,
  permissions: [],
  userCount: 1,
};

const catalog = [
  {
    id: 'p1', code: 'PLATFORM_USE', category: 'PLATFORM', name: 'Работа в платформе', description: 'Базовый доступ',
    riskLevel: 'LOW', audience: 'HUMAN', grantPolicy: 'BASELINE', directGrantAllowed: false, displayOrder: 10, enabled: true, dependencies: [],
  },
  {
    id: 'p2', code: 'ORCHESTRATION_VIEW', category: 'ORCHESTRATION', name: 'Просмотр оркестрации', description: 'Просмотр запусков',
    riskLevel: 'LOW', audience: 'HUMAN', grantPolicy: 'ASSIGNABLE', directGrantAllowed: true, displayOrder: 20, enabled: true, dependencies: [],
  },
  {
    id: 'p3', code: 'ORCHESTRATION_EXECUTE', category: 'ORCHESTRATION', name: 'Запуск оркестрации', description: 'Запуск процессов',
    riskLevel: 'MEDIUM', audience: 'HUMAN', grantPolicy: 'ASSIGNABLE', directGrantAllowed: true, displayOrder: 30, enabled: true, dependencies: ['ORCHESTRATION_VIEW'],
  },
  {
    id: 'p4', code: 'IAM_USERS_MANAGE', category: 'IAM', name: 'Управление пользователями', description: 'Control plane',
    riskLevel: 'CRITICAL', audience: 'HUMAN', grantPolicy: 'ADMIN_ONLY', directGrantAllowed: false, displayOrder: 100, enabled: true, dependencies: [],
  },
  {
    id: 'p5', code: 'ORCHESTRATION_WORKER', category: 'ORCHESTRATION', name: 'Выполнение фоновых задач', description: 'Service capability',
    riskLevel: 'HIGH', audience: 'SERVICE', grantPolicy: 'SERVICE_ONLY', directGrantAllowed: false, displayOrder: 110, enabled: true, dependencies: [],
  },
];

async function installMocks(page: Page, mode: IdentityMode, options: { manageSelf?: boolean } = {}) {
  const user: IamUserDetail = options.manageSelf ? {
    id: adminUserId,
    username: 'admin@example.test',
    displayName: 'IAM Admin',
    email: 'admin@example.test',
    status: 'ACTIVE',
    mustChangePassword: false,
    roles: [
      { id: adminRole.id, code: 'ADMIN', name: 'Администратор', source: 'SYSTEM' },
      { id: userRole.id, code: 'USER', name: 'Пользователь', source: 'SYSTEM' },
    ],
    directPermissions: [],
    effectivePermissions: [{ code: 'IAM_USERS_MANAGE', sources: [{ source: 'ADMIN_WILDCARD', sourceCode: 'ADMIN' }] }],
    lastLoginAt: '2026-07-15T20:00:00Z',
    lastActivityAt: '2026-07-15T20:10:00Z',
    version: 0,
  } : {
    id: managedUserId,
    username: 'user@example.test',
    displayName: 'Regular User',
    email: 'user@example.test',
    status: 'ACTIVE',
    mustChangePassword: false,
    roles: [{ id: userRole.id, code: 'USER', name: 'Пользователь', source: 'SYSTEM' }],
    directPermissions: [],
    effectivePermissions: [{ code: 'PLATFORM_USE', sources: [{ source: 'ROLE', sourceCode: 'USER' }] }],
    lastLoginAt: '2026-07-15T20:00:00Z',
    lastActivityAt: '2026-07-15T20:10:00Z',
    version: 0,
  };
  const state = {
    role: { ...userRole },
    roleUpdateBody: null as Record<string, unknown> | null,
    user,
    freshAuthentication: false,
    reauthenticationBodies: [] as Record<string, unknown>[],
    accessRequests: [] as Array<{ body: Record<string, unknown>; csrfHeader?: string }>,
    profileRequests: [] as Array<{ body: Record<string, unknown>; csrfHeader?: string }>,
    resetRequests: [] as Array<{ body: Record<string, unknown>; csrfHeader?: string }>,
    revokeRequests: [] as Array<{ body: Record<string, unknown>; csrfHeader?: string }>,
  };
  await page.context().addCookies([{ name: 'XSRF-TOKEN', value: 'iam-e2e-csrf', domain: '127.0.0.1', path: '/', sameSite: 'Lax' }]);

  await page.route('**/api/v1/**', async (route) => {
    await route.fulfill({ status: 200, headers, body: route.request().method() === 'GET' ? '[]' : '{}' });
  });

  await page.route('**/api/v1/auth/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    if (pathname === '/api/v1/auth/reauthenticate' && request.method() === 'POST' && mode === 'admin') {
      state.reauthenticationBodies.push(JSON.parse(request.postData() || '{}') as Record<string, unknown>);
      state.freshAuthentication = true;
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          user: {
            userId: adminUserId,
            username: 'admin@example.test',
            displayName: 'IAM Admin',
            email: 'admin@example.test',
            roles: ['ADMIN'],
            permissions: ['IAM_USERS_VIEW', 'IAM_USERS_MANAGE', 'IAM_ROLES_VIEW', 'IAM_ROLES_MANAGE'],
            mustChangePassword: false,
            authenticatedAt: '2026-07-16T04:00:00Z',
          },
        }),
      });
      return;
    }
    if (pathname !== '/api/v1/auth/me' || request.method() !== 'GET') {
      await route.fulfill({ status: 404, headers, body: '{}' });
      return;
    }
    if (mode === 'anonymous') {
      await route.fulfill({ status: 401, headers, body: JSON.stringify({ code: 'UNAUTHENTICATED', message: 'Authentication required' }) });
      return;
    }
    const admin = mode === 'admin';
    await route.fulfill({
      status: 200,
      headers,
      body: JSON.stringify({
        user: {
          userId: admin ? adminUserId : managedUserId,
          username: admin ? 'admin@example.test' : 'user@example.test',
          displayName: admin ? 'IAM Admin' : 'Regular User',
          email: admin ? 'admin@example.test' : 'user@example.test',
          roles: [admin ? 'ADMIN' : 'USER'],
          permissions: admin
            ? ['IAM_USERS_VIEW', 'IAM_USERS_MANAGE', 'IAM_ROLES_VIEW', 'IAM_ROLES_MANAGE']
            : ['PLATFORM_USE'],
          mustChangePassword: false,
        },
      }),
    });
  });

  await page.route('**/api/v1/admin/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const method = request.method();
    if (mode !== 'admin') {
      await route.fulfill({ status: 403, headers, body: JSON.stringify({ code: 'ACCESS_DENIED', message: 'Forbidden' }) });
      return;
    }
    if (pathname === '/api/v1/admin/users' && method === 'GET') {
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        items: [{
          id: '00000000-0000-0000-0000-000000000020', username: 'user@example.test', displayName: 'Regular User', email: 'user@example.test',
          status: 'ACTIVE', mustChangePassword: false, roles: ['USER'], directPermissionCount: 0, effectivePermissionCount: 1,
          lastLoginAt: '2026-07-15T20:00:00Z', lastActivityAt: '2026-07-15T20:10:00Z', version: 0,
        }], page: 0, size: 25, totalElements: 1, totalPages: 1,
      }) });
      return;
    }
    if (pathname === '/api/v1/admin/users' && method === 'POST') {
      await route.fulfill({ status: 201, headers, body: JSON.stringify({
        user: {
          id: '00000000-0000-0000-0000-000000000030', username: 'new.user', displayName: 'New User', email: 'new@example.test', status: 'ACTIVE',
          mustChangePassword: true, roles: [{ id: userRole.id, code: 'USER', name: 'Пользователь', source: 'SYSTEM' }], directPermissions: [], effectivePermissions: [], version: 0,
        },
        temporaryPassword: 'E2e-One-Time-Secret!42',
        expiresAt: '2030-01-01T00:00:00Z',
      }) });
      return;
    }
    if (pathname === `/api/v1/admin/users/${state.user.id}` && method === 'GET') {
      await route.fulfill({ status: 200, headers, body: JSON.stringify(state.user) });
      return;
    }
    if (pathname === `/api/v1/admin/users/${state.user.id}` && method === 'PATCH') {
      const body = JSON.parse(request.postData() || '{}') as Record<string, unknown>;
      state.profileRequests.push({ body, csrfHeader: request.headers()['x-xsrf-token'] });
      state.user = {
        ...state.user,
        displayName: String(body.displayName),
        email: typeof body.email === 'string' ? body.email : null,
        status: body.status as IamUserDetail['status'],
        version: state.user.version + 1,
      };
      await route.fulfill({ status: 200, headers, body: JSON.stringify(state.user) });
      return;
    }
    if (pathname === `/api/v1/admin/users/${state.user.id}/access` && method === 'PUT') {
      const body = JSON.parse(request.postData() || '{}') as Record<string, unknown>;
      state.accessRequests.push({ body, csrfHeader: request.headers()['x-xsrf-token'] });
      const directPermissions = Array.isArray(body.directPermissions)
        ? body.directPermissions.filter((value): value is string => typeof value === 'string')
        : [];
      if (directPermissions.some((code) => code.startsWith('IAM_') || code === 'ORCHESTRATION_WORKER')) {
        await route.fulfill({ status: 403, headers, body: JSON.stringify({ code: 'IAM_PERMISSION_NOT_ASSIGNABLE', message: 'Forbidden permission' }) });
        return;
      }
      const roleIds = Array.isArray(body.roleIds)
        ? body.roleIds.filter((value): value is string => typeof value === 'string')
        : [];
      const hadAdmin = state.user.roles.some((role) => role.code === 'ADMIN');
      const hasAdmin = roleIds.includes(adminRole.id);
      if (hadAdmin !== hasAdmin && !state.freshAuthentication) {
        await route.fulfill({ status: 403, headers, body: JSON.stringify({ code: 'RECENT_AUTH_REQUIRED', message: 'Fresh authentication required' }) });
        return;
      }
      const roles: IamUserDetail['roles'] = [];
      if (roleIds.includes(adminRole.id)) roles.push({ id: adminRole.id, code: 'ADMIN', name: 'Администратор', source: 'SYSTEM' });
      if (roleIds.includes(userRole.id)) roles.push({ id: userRole.id, code: 'USER', name: 'Пользователь', source: 'SYSTEM' });
      const effectivePermissions: IamUserDetail['effectivePermissions'] = roles.some((role) => role.code === 'ADMIN')
        ? [{ code: 'IAM_USERS_MANAGE', sources: [{ source: 'ADMIN_WILDCARD', sourceCode: 'ADMIN' }] }]
        : [{ code: 'PLATFORM_USE', sources: [{ source: 'ROLE', sourceCode: 'USER' }] }];
      directPermissions.forEach((code) => effectivePermissions.push({ code, sources: [{ source: 'DIRECT' }] }));
      state.user = {
        ...state.user,
        roles,
        directPermissions,
        effectivePermissions,
        version: state.user.version + 1,
      };
      state.freshAuthentication = false;
      await route.fulfill({ status: 200, headers, body: JSON.stringify(state.user) });
      return;
    }
    if (pathname === `/api/v1/admin/users/${state.user.id}/temporary-password` && method === 'POST') {
      const body = JSON.parse(request.postData() || '{}') as Record<string, unknown>;
      state.resetRequests.push({ body, csrfHeader: request.headers()['x-xsrf-token'] });
      if (!state.freshAuthentication) {
        await route.fulfill({ status: 403, headers, body: JSON.stringify({ code: 'RECENT_AUTH_REQUIRED', message: 'Fresh authentication required' }) });
        return;
      }
      state.freshAuthentication = false;
      await route.fulfill({ status: 200, headers, body: JSON.stringify({
        temporaryPassword: 'Reset-Only-Once-Secret!42',
        expiresAt: '2030-01-01T00:00:00Z',
      }) });
      return;
    }
    if (pathname === `/api/v1/admin/users/${state.user.id}/sessions/revoke` && method === 'POST') {
      const body = JSON.parse(request.postData() || '{}') as Record<string, unknown>;
      state.revokeRequests.push({ body, csrfHeader: request.headers()['x-xsrf-token'] });
      await route.fulfill({ status: 204, headers: { 'cache-control': 'no-store' } });
      return;
    }
    if (pathname === '/api/v1/admin/roles' && method === 'GET') {
      await route.fulfill({ status: 200, headers, body: JSON.stringify([adminRole, state.role]) });
      return;
    }
    if (pathname === '/api/v1/admin/permissions' && method === 'GET') {
      await route.fulfill({ status: 200, headers, body: JSON.stringify(catalog) });
      return;
    }
    if (pathname === `/api/v1/admin/roles/${userRole.id}/permissions` && method === 'PUT') {
      state.roleUpdateBody = JSON.parse(request.postData() || '{}') as Record<string, unknown>;
      state.role = { ...state.role, permissions: state.roleUpdateBody.permissions as string[], version: state.role.version + 1, securityVersion: state.role.securityVersion + 1 };
      await route.fulfill({ status: 200, headers, body: JSON.stringify({ role: state.role, affectedUsers: 2, sessionsInvalidated: true }) });
      return;
    }
    await route.fulfill({ status: 404, headers, body: JSON.stringify({ code: 'NOT_MOCKED', message: `${method} ${pathname}` }) });
  });
  return state;
}

test.describe('IAM settings journeys', () => {
  test('anonymous and USER deep links never mount an administrative screen', async ({ page }) => {
    await installMocks(page, 'anonymous');
    await page.goto('/users');
    await expect(page).toHaveURL(/\/login/);
    await expect(page.locator('#root-layout')).toHaveCount(0);

    await page.unrouteAll({ behavior: 'wait' });
    await installMocks(page, 'user');
    await page.goto('/users');
    await expect(page.getByRole('heading', { name: 'Недостаточно прав' })).toBeVisible();
    await expect(page.getByText('Пользователи', { exact: true })).toHaveCount(0);
  });

  test('administrator creates a user and the one-time secret disappears on close', async ({ page }) => {
    await installMocks(page, 'admin');
    await page.goto('/users');
    await expect(page.getByRole('heading', { name: 'Пользователи' })).toBeVisible();
    await expect(page.getByText('Regular User')).toBeVisible();

    await page.getByRole('button', { name: 'Создать пользователя' }).click();
    const dialog = page.getByRole('dialog', { name: 'Новый пользователь' });
    await dialog.getByLabel('Имя').fill('New User');
    await dialog.getByLabel('Логин').fill('new.user');
    await dialog.getByLabel(/Email/).fill('new@example.test');
    await dialog.getByRole('button', { name: 'Создать' }).click();

    await expect(page.getByText('E2e-One-Time-Secret!42')).toBeVisible();
    await page.getByRole('button', { name: 'Я сохранил пароль' }).click();
    await expect(page.getByText('E2e-One-Time-Secret!42')).toHaveCount(0);
    expect(await page.evaluate(() => JSON.stringify({ ...localStorage }))).not.toContain('E2e-One-Time-Secret!42');
  });

  test('administrator grants and removes dependency-closed direct permissions with session revocation feedback', async ({ page }) => {
    const state = await installMocks(page, 'admin');
    await page.goto(`/users/${managedUserId}?tab=access`);
    await expect(page.getByRole('heading', { name: 'Роли и доступ' })).toBeVisible();

    await page.getByRole('checkbox', { name: /Запуск оркестрации ORCHESTRATION_EXECUTE/ }).check();
    await expect(page.getByText('3 итоговых прав · предпросмотр')).toBeVisible();
    await expect(page.getByRole('checkbox', { name: /Просмотр оркестрации ORCHESTRATION_VIEW/ })).toBeChecked();
    await expect(page.getByRole('checkbox', { name: /Просмотр оркестрации ORCHESTRATION_VIEW/ })).toBeDisabled();
    await page.getByLabel('Причина изменения').fill('Grant execution for the current project');
    await page.getByRole('button', { name: 'Сохранить доступ' }).click();

    await expect(page.getByText('Доступ обновлён; прежние сессии пользователя отозваны.')).toBeVisible();
    expect(state.accessRequests).toHaveLength(1);
    expect(state.accessRequests[0]).toMatchObject({
      body: {
        roleIds: [userRole.id],
        directPermissions: expect.arrayContaining(['ORCHESTRATION_VIEW', 'ORCHESTRATION_EXECUTE']),
        version: 0,
        reason: 'Grant execution for the current project',
        confirmed: false,
      },
      csrfHeader: 'iam-e2e-csrf',
    });

    await page.getByRole('checkbox', { name: /Запуск оркестрации ORCHESTRATION_EXECUTE/ }).uncheck();
    await expect(page.getByText('2 итоговых прав · предпросмотр')).toBeVisible();
    await expect(page.getByRole('checkbox', { name: /Просмотр оркестрации ORCHESTRATION_VIEW/ })).toBeEnabled();
    await page.getByRole('checkbox', { name: /Просмотр оркестрации ORCHESTRATION_VIEW/ }).uncheck();
    await expect(page.getByText('1 итоговых прав · предпросмотр')).toBeVisible();
    await page.getByLabel('Причина изменения').fill('Revoke orchestration access');
    await page.getByRole('button', { name: 'Сохранить доступ' }).click();

    await expect.poll(() => state.accessRequests.length).toBe(2);
    expect(state.accessRequests[1].body).toMatchObject({
      roleIds: [userRole.id],
      directPermissions: [],
      version: 1,
      reason: 'Revoke orchestration access',
      confirmed: false,
    });
  });

  test('human access editor never exposes ADMIN_ONLY or SERVICE capabilities as grants', async ({ page }) => {
    await installMocks(page, 'admin');
    await page.goto(`/users/${managedUserId}?tab=access`);

    await expect(page.getByRole('checkbox', { name: /Запуск оркестрации ORCHESTRATION_EXECUTE/ })).toBeVisible();
    await expect(page.getByRole('checkbox', { name: /IAM_USERS_MANAGE/ })).toHaveCount(0);
    await expect(page.getByRole('checkbox', { name: /ORCHESTRATION_WORKER/ })).toHaveCount(0);
    await expect(page.getByText('Управление пользователями')).toHaveCount(0);
    await expect(page.getByText('Выполнение фоновых задач')).toHaveCount(0);
  });

  test('self-management UI prevents disabling the current administrator or removing own ADMIN role', async ({ page }) => {
    await installMocks(page, 'admin', { manageSelf: true });
    await page.goto(`/users/${adminUserId}`);

    await expect(page.getByText('Это вы')).toBeVisible();
    await expect(page.getByLabel('Статус')).toBeDisabled();
    await page.getByRole('tab', { name: 'Доступ' }).click();
    await expect(page.getByRole('checkbox', { name: /Администратор ADMIN/ })).toBeChecked();
    await expect(page.getByRole('checkbox', { name: /Администратор ADMIN/ })).toBeDisabled();
    await expect(page.getByText('Собственную роль ADMIN снять нельзя.')).toBeVisible();
  });

  test('administrator deactivates a user and explicitly revokes all sessions with audited reasons', async ({ page }) => {
    const state = await installMocks(page, 'admin');
    await page.goto(`/users/${managedUserId}`);

    await page.getByLabel('Статус').selectOption('DISABLED');
    await page.getByLabel('Причина изменения').fill('User left the project');
    await page.getByRole('button', { name: 'Сохранить' }).click();
    const deactivation = page.getByRole('alertdialog', { name: 'Отключить Regular User?' });
    await deactivation.getByRole('button', { name: 'Отключить' }).click();
    await expect(page.getByText('Профиль пользователя обновлён.')).toBeVisible();
    expect(state.profileRequests).toEqual([{
      body: {
        displayName: 'Regular User',
        email: 'user@example.test',
        status: 'DISABLED',
        version: 0,
        reason: 'User left the project',
      },
      csrfHeader: 'iam-e2e-csrf',
    }]);

    await page.getByRole('tab', { name: 'Безопасность' }).click();
    const revokeCard = page.locator('article').filter({ hasText: 'Завершить все сессии' });
    await revokeCard.getByLabel('Причина').fill('Terminate every remaining session');
    await revokeCard.getByRole('button', { name: 'Завершить сессии' }).click();

    await expect(page.getByText('Все активные сессии пользователя завершены.')).toBeVisible();
    expect(state.revokeRequests).toEqual([{
      body: { reason: 'Terminate every remaining session' },
      csrfHeader: 'iam-e2e-csrf',
    }]);
  });

  test('temporary password reset requires reauthentication and clears the one-time secret on close', async ({ page }) => {
    const state = await installMocks(page, 'admin');
    await page.goto(`/users/${managedUserId}?tab=security`);

    const resetCard = page.locator('article').filter({ hasText: 'Новый временный пароль' });
    await resetCard.getByLabel('Причина').fill('Account recovery requested');
    await resetCard.getByRole('button', { name: 'Сгенерировать' }).click();

    const reauthentication = page.getByRole('dialog', { name: 'Подтвердите действие' });
    await expect(reauthentication).toContainText('сброс пароля пользователя');
    await reauthentication.getByLabel('Текущий пароль').fill('Current admin password 2026!');
    await reauthentication.getByRole('button', { name: 'Подтвердить' }).click();

    await expect(page.getByText('Reset-Only-Once-Secret!42')).toBeVisible();
    expect(state.reauthenticationBodies).toEqual([{ password: 'Current admin password 2026!' }]);
    expect(state.resetRequests).toHaveLength(2);
    expect(state.resetRequests[1]).toEqual({
      body: { reason: 'Account recovery requested' },
      csrfHeader: 'iam-e2e-csrf',
    });
    await page.getByRole('button', { name: 'Я сохранил пароль' }).click();
    await expect(page.getByText('Reset-Only-Once-Secret!42')).toHaveCount(0);
    expect(await page.evaluate(() => JSON.stringify({ ...localStorage }))).not.toContain('Reset-Only-Once-Secret!42');
  });

  test('ADMIN assignment requires confirmation and a fresh authenticated session before retry', async ({ page }) => {
    const state = await installMocks(page, 'admin');
    await page.goto(`/users/${managedUserId}?tab=access`);

    await page.getByRole('checkbox', { name: /Администратор ADMIN/ }).check();
    await page.getByLabel('Причина изменения').fill('Promote incident commander');
    await page.getByRole('button', { name: 'Сохранить доступ' }).click();
    const confirmation = page.getByRole('alertdialog', { name: 'Изменить роль ADMIN?' });
    await confirmation.getByRole('button', { name: 'Подтвердить изменение' }).click();

    const reauthentication = page.getByRole('dialog', { name: 'Подтвердите действие' });
    await expect(reauthentication).toContainText('назначение роли ADMIN');
    await reauthentication.getByLabel('Текущий пароль').fill('Current admin password 2026!');
    await reauthentication.getByRole('button', { name: 'Подтвердить' }).click();

    await expect(page.getByText('Доступ обновлён; прежние сессии пользователя отозваны.')).toBeVisible();
    expect(state.reauthenticationBodies).toEqual([{ password: 'Current admin password 2026!' }]);
    expect(state.accessRequests).toHaveLength(2);
    expect(state.accessRequests[1].body).toMatchObject({
      roleIds: expect.arrayContaining([adminRole.id, userRole.id]),
      directPermissions: [],
      version: 0,
      reason: 'Promote incident commander',
      confirmed: true,
    });
  });

  test('role editor previews impact and submits dependency-closed permissions', async ({ page }) => {
    const state = await installMocks(page, 'admin');
    await page.goto('/access?role=USER');
    await expect(page.getByRole('heading', { name: /Права и роли/ })).toBeVisible();

    await page.getByRole('checkbox', { name: /Запуск оркестрации ORCHESTRATION_EXECUTE/ }).check();
    await page.getByLabel('Причина изменения').fill('Enable orchestrations for users');
    await page.getByRole('button', { name: 'Сохранить' }).click();
    await expect(page.getByRole('dialog', { name: 'Влияние изменения роли' })).toBeVisible();
    await expect(page.getByText('Затронуто пользователей: 2')).toBeVisible();
    await page.getByRole('button', { name: 'Применить и отозвать сессии' }).click();

    await expect(page.getByText(/Сессии 2 пользователей отозваны/)).toBeVisible();
    expect(state.roleUpdateBody).toMatchObject({
      permissions: expect.arrayContaining(['PLATFORM_USE', 'ORCHESTRATION_VIEW', 'ORCHESTRATION_EXECUTE']),
      version: 0,
      reason: 'Enable orchestrations for users',
    });
  });
});
