import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { Bell, Settings } from 'lucide-react';
import { SettingsShell, type NavItemDef } from './SettingsShell';

const NAV_ITEMS: NavItemDef[] = [
  { id: 'general', label: 'Общее', icon: Settings },
  { id: 'notifications', label: 'Уведомления', icon: Bell },
];

afterEach(() => {
  cleanup();
  document.getElementById('root-layout')?.remove();
  document.body.style.overflow = '';
});

describe('SettingsShell dialog', () => {
  it('can reuse the existing application main landmark on IAM pages', () => {
    render(
      <main>
        <SettingsShell
          navItems={NAV_ITEMS}
          activeTabId="general"
          onTabChange={vi.fn()}
          pageTitle=""
          pageContentAs="div"
        >
          <h1>Пользователи</h1>
        </SettingsShell>
      </main>,
    );

    expect(screen.getAllByRole('main')).toHaveLength(1);
    expect(screen.getByRole('heading', { level: 1, name: 'Пользователи' })).not.toBeNull();
  });

  it('renders an accessible modal, selects a tab and isolates the page underneath', () => {
    const rootLayout = document.createElement('div');
    rootLayout.id = 'root-layout';
    document.body.appendChild(rootLayout);
    const onTabChange = vi.fn();

    const view = render(
      <SettingsShell
        navItems={NAV_ITEMS}
        activeTabId="general"
        onTabChange={onTabChange}
        pageTitle="Общее"
        presentation="dialog"
        onClose={vi.fn()}
      >
        <p>Содержимое настроек</p>
      </SettingsShell>,
    );

    expect(screen.getByRole('dialog', { name: 'Настройки' })).not.toBeNull();
    expect(screen.getByRole('tab', { name: 'Общее' }).getAttribute('aria-selected')).toBe('true');
    expect(screen.getByRole('tabpanel', { name: 'Общее' })).not.toBeNull();
    expect(rootLayout.hasAttribute('inert')).toBe(true);
    expect(rootLayout.getAttribute('aria-hidden')).toBe('true');
    expect(document.activeElement).toBe(screen.getByRole('dialog', { name: 'Настройки' }));

    fireEvent.click(screen.getByRole('tab', { name: 'Уведомления' }));
    expect(onTabChange).toHaveBeenCalledWith('notifications');

    view.unmount();
    expect(rootLayout.hasAttribute('inert')).toBe(false);
    expect(rootLayout.hasAttribute('aria-hidden')).toBe(false);
  });

  it('supports keyboard tab navigation and closes with Escape or the backdrop', () => {
    const onTabChange = vi.fn();
    const onClose = vi.fn();

    render(
      <SettingsShell
        navItems={NAV_ITEMS}
        activeTabId="general"
        onTabChange={onTabChange}
        pageTitle="Общее"
        presentation="dialog"
        onClose={onClose}
      >
        <p>Содержимое настроек</p>
      </SettingsShell>,
    );

    const generalTab = screen.getByRole('tab', { name: 'Общее' });
    fireEvent.keyDown(generalTab, { key: 'ArrowDown' });
    expect(onTabChange).toHaveBeenCalledWith('notifications');
    expect(document.activeElement).toBe(screen.getByRole('tab', { name: 'Уведомления' }));

    fireEvent.keyDown(screen.getByRole('dialog', { name: 'Настройки' }), { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(1);

    fireEvent.mouseDown(screen.getByTestId('settings-backdrop'));
    expect(onClose).toHaveBeenCalledTimes(2);
  });
});
