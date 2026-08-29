import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DetailsDrawer } from './DetailsDrawer';
import { DetailsDrawerActionBar } from './DetailsDrawerActionBar';

describe('DetailsDrawer', () => {
  afterEach(cleanup);

  it('composes reusable header, body and footer regions', () => {
    const onOpenChange = vi.fn();

    render(
      <DetailsDrawer
        open
        onOpenChange={onOpenChange}
        title="Проверка качества"
        variant="peek"
        size="large"
        headerActions={<button type="button">Следующая</button>}
        actions={<button type="button">Сохранить</button>}
      >
        <p>Содержимое проверки</p>
      </DetailsDrawer>,
    );

    const dialog = screen.getByRole('dialog', { name: 'Проверка качества' });
    expect(dialog.getAttribute('data-variant')).toBe('peek');
    expect(dialog.getAttribute('data-size')).toBe('large');
    expect(dialog.querySelector('[data-details-drawer-header="true"]')).toBeTruthy();
    const drawerBody = dialog.querySelector('[data-details-drawer-body="true"]');
    expect(drawerBody).toBeTruthy();
    expect(drawerBody?.getAttribute('data-native-scrollbar-appearance'))
      .toBe('compact');
    expect(dialog.querySelector('[data-details-drawer-footer="true"]')).toBeTruthy();
    expect(within(dialog).getByText('Содержимое проверки')).toBeTruthy();

    fireEvent.click(within(dialog).getByRole('button', { name: 'Закрыть панель' }));
    expect(onOpenChange).toHaveBeenCalledWith(false);
  });

  it('keeps vertical wheel scrolling available from the outer drawer edge', () => {
    render(
      <DetailsDrawer
        open
        onOpenChange={vi.fn()}
        title="Проверка качества"
      >
        <div style={{ height: 600 }}>Длинное содержимое</div>
      </DetailsDrawer>,
    );

    const dialog = screen.getByRole('dialog', { name: 'Проверка качества' });
    const drawerBody = dialog.querySelector(
      '[data-details-drawer-body="true"]',
    ) as HTMLDivElement;
    Object.defineProperties(drawerBody, {
      clientHeight: { configurable: true, value: 200 },
      scrollHeight: { configurable: true, value: 600 },
    });

    drawerBody.scrollTop = 40;
    fireEvent.wheel(dialog, { deltaY: 120 });
    expect(drawerBody.scrollTop).toBe(160);

    fireEvent.wheel(drawerBody, { deltaY: 120 });
    expect(drawerBody.scrollTop).toBe(160);

    fireEvent.wheel(dialog, { ctrlKey: true, deltaY: 120 });
    expect(drawerBody.scrollTop).toBe(160);
  });

  it('exposes an end-aligned sticky edge-to-edge action-bar contract', () => {
    const { container } = render(
      <DetailsDrawerActionBar>
        <button type="button">Проверить</button>
      </DetailsDrawerActionBar>,
    );

    const actionBar = container.querySelector(
      '[data-details-drawer-action-bar="true"]',
    );
    expect(actionBar?.getAttribute('data-align')).toBe('end');
    expect(actionBar?.getAttribute('data-sticky')).toBe('true');
    expect(actionBar?.getAttribute('data-edge-to-edge')).toBe('true');
  });
});
