import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../hooks/useRouter';
import { useSidebarStore } from '../state/useSidebarStore';
import { useUserStore } from '../state/useUserStore';
import { RootSidebar } from './RootSidebar';

vi.mock('./SystemMetricsWidget', () => ({ SystemMetricsWidget: () => null }));

class ResizeObserverMock { observe() {} unobserve() {} disconnect() {} }

describe('Audit navigation guard', () => {
  const originalResizeObserver = globalThis.ResizeObserver;

  beforeAll(() => { globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver; });
  beforeEach(() => {
    window.history.replaceState({}, '', '/chat');
    useSidebarStore.setState({ isCollapsed: false, openGroupIds: [] });
  });
  afterEach(cleanup);
  afterAll(() => { globalThis.ResizeObserver = originalResizeObserver; });

  it('показывает Аудит для ADMIN без ожидания server capability', () => {
    useUserStore.setState({
      user: { id: 'admin', name: 'Admin', email: 'admin@example.test', initials: 'AD', roles: ['ADMIN'], permissions: [] },
      status: 'authenticated', authIssue: null, isAuthenticated: true,
    });
    render(<RouterProvider><RootSidebar /></RouterProvider>);
    const navigation = within(screen.getByRole('navigation'));
    const auditButton = navigation.getByRole('button', { name: 'Аудит' });
    const promptsButton = navigation.getByRole('button', { name: 'Промпты' });
    const projectsButton = navigation.getByRole('button', { name: 'Проекты' });

    expect(auditButton).toBeTruthy();
    expect(promptsButton.compareDocumentPosition(auditButton) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(auditButton.compareDocumentPosition(projectsButton) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('оставляет в административном разделе только пользователей и роли', () => {
    useUserStore.setState({
      user: {
        id: 'admin', name: 'Admin', email: 'admin@example.test', initials: 'AD', roles: ['ADMIN'],
        permissions: ['PUSH_QUALITY_PROMPT_EDIT', 'IAM_USERS_VIEW', 'IAM_ROLES_VIEW'],
      },
      status: 'authenticated', authIssue: null, isAuthenticated: true,
    });
    render(<RouterProvider><RootSidebar /></RouterProvider>);

    const navigation = within(screen.getByRole('navigation'));
    const promptsButton = navigation.getByRole('button', { name: 'Промпты' });
    const administrationButton = navigation.getByRole('button', { name: 'Управление' });
    const auditButton = navigation.getByRole('button', { name: 'Аудит' });

    expect(promptsButton.compareDocumentPosition(administrationButton) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(administrationButton.compareDocumentPosition(auditButton) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();

    fireEvent.click(administrationButton);
    const usersButton = navigation.getByRole('button', { name: 'Пользователи' });
    const rolesButton = navigation.getByRole('button', { name: 'Права и роли' });

    expect(usersButton.compareDocumentPosition(rolesButton) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(navigation.queryByRole('button', { name: 'Шаблоны проверок' })).toBeNull();

    fireEvent.click(usersButton);
    expect(window.location.pathname).toBe('/users');
    fireEvent.click(rolesButton);
    expect(window.location.pathname).toBe('/access');
  });

  it('скрывает управление пользователями и ролями без роли ADMIN', () => {
    useUserStore.setState({
      user: {
        id: 'user', name: 'User', email: 'user@example.test', initials: 'US', roles: ['USER'],
        permissions: ['IAM_USERS_VIEW', 'IAM_ROLES_VIEW'],
      },
      status: 'authenticated', authIssue: null, isAuthenticated: true,
    });
    render(<RouterProvider><RootSidebar /></RouterProvider>);

    const navigation = within(screen.getByRole('navigation'));
    expect(navigation.queryByRole('button', { name: 'Управление' })).toBeNull();
    expect(navigation.queryByRole('button', { name: 'Шаблоны проверок' })).toBeNull();
    expect(navigation.queryByRole('button', { name: 'Пользователи' })).toBeNull();
    expect(navigation.queryByRole('button', { name: 'Права и роли' })).toBeNull();
  });

  it('не показывает Аудит пользователю без роли ADMIN даже с AUDIT_VIEW', () => {
    useUserStore.setState({
      user: { id: 'user', name: 'User', email: 'user@example.test', initials: 'US', roles: ['USER'], permissions: ['AUDIT_VIEW'] },
      status: 'authenticated', authIssue: null, isAuthenticated: true,
    });
    render(<RouterProvider><RootSidebar /></RouterProvider>);
    expect(within(screen.getByRole('navigation')).queryByRole('button', { name: 'Аудит' })).toBeNull();
  });
});
