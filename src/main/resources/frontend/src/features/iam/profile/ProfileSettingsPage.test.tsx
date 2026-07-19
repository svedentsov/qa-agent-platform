import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { authApi } from '../../auth/authApi';
import { useAuthStore } from '../../../state/useUserStore';

vi.mock('../../settings/features/UiSettingsPanel', () => ({
  UiSettingsPanel: () => <div>UI SETTINGS</div>,
}));
vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => ({ replace: vi.fn() }),
}));

import { ProfileSettingsPage } from './ProfileSettingsPage';

describe('ProfileSettingsPage', () => {
  beforeEach(() => {
    useAuthStore.setState({
      user: {
        id: 'user-42',
        username: 'qa.lead',
        name: 'QA Lead',
        email: 'qa.lead@example.test',
        initials: 'QL',
        roles: ['USER'],
        permissions: ['PLATFORM_USE'],
      },
      status: 'authenticated',
      authIssue: null,
      isAuthenticated: true,
    });
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('updates the display name from the self-service response without changing access', async () => {
    vi.spyOn(authApi, 'updateProfile').mockResolvedValue({
      userId: 'user-42',
      username: 'qa.lead',
      displayName: 'QA Lead Updated',
      email: 'qa.lead@example.test',
      roles: ['USER'],
      permissions: ['PLATFORM_USE'],
    });
    const user = userEvent.setup();
    render(<ProfileSettingsPage />);

    const input = screen.getByRole('textbox', { name: 'Отображаемое имя' });
    await user.clear(input);
    await user.type(input, 'QA Lead Updated');
    await user.click(screen.getByRole('button', { name: 'Сохранить имя' }));

    await waitFor(() => expect(authApi.updateProfile).toHaveBeenCalledWith({
      displayName: 'QA Lead Updated',
    }));
    expect(await screen.findByText('Профиль обновлён.')).not.toBeNull();
    expect(useAuthStore.getState().user).toMatchObject({
      name: 'QA Lead Updated',
      roles: ['USER'],
      permissions: ['PLATFORM_USE'],
    });
  });
});
