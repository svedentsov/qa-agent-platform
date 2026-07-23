import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import type { ReactNode } from 'react';
import { useAuthStore } from '../../state/useUserStore';

const router = { pathname: '/users', search: '', navigate: vi.fn(), replace: vi.fn() };

vi.mock('../../hooks/useRouter', () => ({ useRouter: () => router }));
vi.mock('./layouts/SettingsShell', () => ({
  SettingsShell: ({ navItems, hideSidebar, flushPageContent, pageContentAs, onTabChange, children }: {
    navItems: Array<{ id: string; label: string }>;
    hideSidebar?: boolean;
    flushPageContent?: boolean;
    pageContentAs?: 'main' | 'div';
    onTabChange: (id: string) => void;
    children: ReactNode;
  }) => (
    <div
      data-testid="settings-shell"
      data-page-content-as={pageContentAs}
      data-flush-page-content={String(Boolean(flushPageContent))}
    >
      {!hideSidebar && (
        <nav>
          {navItems.map((item) => (
            <button
              key={item.id}
              type="button"
              data-testid={`settings-tab-${item.id}`}
              onClick={() => onTabChange(item.id)}
            >
              {item.label}
            </button>
          ))}
        </nav>
      )}
      {children}
    </div>
  ),
}));
vi.mock('../iam/users/UsersPage', () => ({ UsersPage: () => <div>IAM USERS SCREEN</div> }));
vi.mock('../iam/users/UserDetailsPage', () => ({ UserDetailsPage: () => <div>IAM USER DETAILS</div> }));
vi.mock('../iam/access/RolesPage', () => ({ RolesPage: () => <div>IAM ROLES SCREEN</div> }));
vi.mock('../iam/profile/ProfileSettingsPage', () => ({ ProfileSettingsPage: () => <div>PROFILE SCREEN</div> }));
vi.mock('./features/LlmConnectionPanel', () => ({ LlmConnectionPanel: () => <div>LLM SCREEN</div> }));
vi.mock('./SettingsActions', () => ({ SettingsActions: () => null }));

import { SettingsPage } from './SettingsPage';

describe('settings IAM route guards', () => {
  afterEach(() => cleanup());
  beforeEach(() => {
    router.pathname = '/users';
    router.search = '';
    router.navigate.mockReset();
    router.replace.mockReset();
  });

  it('does not render admin navigation or screen for a normal USER', () => {
    useAuthStore.setState({
      user: { id: 'u1', name: 'User', email: 'u@example.test', initials: 'U', roles: ['USER'], permissions: ['PLATFORM_USE'] },
      status: 'authenticated',
      isAuthenticated: true,
    });

    render(<SettingsPage />);

    expect(screen.queryByText('IAM USERS SCREEN')).toBeNull();
    expect(screen.queryByText('Пользователи')).toBeNull();
    expect(screen.getByRole('heading', { name: 'Недостаточно прав' })).not.toBeNull();
  });

  it('opens the general settings dialog over the current page without a redirect', () => {
    router.pathname = '/docs';
    useAuthStore.setState({
      user: { id: 'u1', name: 'User', email: 'u@example.test', initials: 'U', roles: ['USER'], permissions: ['PLATFORM_USE'] },
      status: 'authenticated',
      isAuthenticated: true,
    });

    render(<SettingsPage overlay onClose={vi.fn()} />);

    expect(router.replace).not.toHaveBeenCalled();
    expect(router.navigate).not.toHaveBeenCalled();
    expect(router.pathname).toBe('/docs');
    expect(screen.getByText('Общее')).not.toBeNull();
    expect(screen.getByText('PROFILE SCREEN')).not.toBeNull();
  });

  it('switches modal sections locally without changing the current page URL', () => {
    router.pathname = '/audit';
    useAuthStore.setState({
      user: {
        id: 'a1', name: 'Admin', email: 'a@example.test', initials: 'A', roles: ['ADMIN'],
        permissions: ['SYSTEM_SETTINGS_VIEW', 'SYSTEM_SETTINGS_MANAGE'],
      },
      status: 'authenticated',
      isAuthenticated: true,
    });

    render(<SettingsPage overlay onClose={vi.fn()} />);
    fireEvent.click(screen.getByTestId('settings-tab-system/llm'));

    expect(router.navigate).not.toHaveBeenCalled();
    expect(router.replace).not.toHaveBeenCalled();
    expect(router.pathname).toBe('/audit');
    expect(screen.getByText('LLM SCREEN')).not.toBeNull();
    expect(screen.queryByText('PROFILE SCREEN')).toBeNull();
  });

  it('renders the users route with role and permission without duplicating it in settings navigation', () => {
    useAuthStore.setState({
      user: {
        id: 'a1', name: 'Admin', email: 'a@example.test', initials: 'A',
        roles: ['ADMIN'], permissions: ['IAM_USERS_VIEW', 'IAM_USERS_MANAGE'],
      },
      status: 'authenticated',
      isAuthenticated: true,
    });

    render(<SettingsPage />);

    expect(screen.getByText('IAM USERS SCREEN')).not.toBeNull();
    expect(screen.queryByText('Пользователи')).toBeNull();
    expect(screen.queryByText('Права и роли')).toBeNull();
    expect(screen.queryByText('Общее')).toBeNull();
    expect(screen.getByTestId('settings-shell').getAttribute('data-page-content-as')).toBe('div');
    expect(screen.getByTestId('settings-shell').getAttribute('data-flush-page-content')).toBe('true');
  });

  it('renders the access route without the personal and system settings sidebar', () => {
    router.pathname = '/access';
    useAuthStore.setState({
      user: {
        id: 'a1', name: 'Admin', email: 'a@example.test', initials: 'A', roles: ['ADMIN'],
        permissions: ['IAM_ROLES_VIEW', 'IAM_ROLES_MANAGE', 'SYSTEM_SETTINGS_VIEW'],
      },
      status: 'authenticated',
      isAuthenticated: true,
    });

    render(<SettingsPage />);

    expect(screen.getByText('IAM ROLES SCREEN')).not.toBeNull();
    expect(screen.queryByText('Общее')).toBeNull();
    expect(screen.queryByText('Языковая модель')).toBeNull();
    expect(screen.getByTestId('settings-shell').getAttribute('data-page-content-as')).toBe('div');
    expect(screen.getByTestId('settings-shell').getAttribute('data-flush-page-content')).toBe('true');
  });

  it('renders user details at the root IAM route without a settings redirect', () => {
    router.pathname = '/users/123e4567-e89b-12d3-a456-426614174000';
    useAuthStore.setState({
      user: {
        id: 'a1', name: 'Admin', email: 'a@example.test', initials: 'A', roles: ['ADMIN'],
        permissions: ['IAM_USERS_VIEW'],
      },
      status: 'authenticated',
      isAuthenticated: true,
    });

    render(<SettingsPage />);

    expect(screen.getByText('IAM USER DETAILS')).not.toBeNull();
    expect(screen.getByTestId('settings-shell').getAttribute('data-flush-page-content')).toBe('true');
    expect(router.replace).not.toHaveBeenCalled();
    expect(router.navigate).not.toHaveBeenCalled();
  });
});
