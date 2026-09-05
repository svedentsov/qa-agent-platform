import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DetailsDrawer } from './DetailsDrawer';
import { DetailsDrawerActionBar } from './DetailsDrawerActionBar';
import { DetailsDrawerPeekHeader } from './DetailsDrawerPeekHeader';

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

  it('renders peek title metadata as an accessible definition list', () => {
    const { container } = render(
      <DetailsDrawerPeekHeader
        title="Проверка качества"
        metadata={{
          ariaLabel: 'Параметры проверки',
          items: [
            { id: 'code', label: 'Код', value: 'CHECK_1' },
            { id: 'state', label: 'Состояние', value: 'Активна' },
          ],
        }}
      />,
    );

    expect(screen.getByText('Проверка качества')).toBeTruthy();
    const metadata = container.querySelector('dl');
    expect(metadata?.getAttribute('aria-label')).toBe('Параметры проверки');
    expect(metadata?.querySelectorAll('dt')).toHaveLength(2);
    expect(metadata?.querySelectorAll('dd')).toHaveLength(2);
    expect(within(metadata as HTMLDListElement).getByText('Код')).toBeTruthy();
    expect(within(metadata as HTMLDListElement).getByText('CHECK_1')).toBeTruthy();
  });

  it('can reuse the same shell inside a parent right-column layout', () => {
    render(
      <div data-testid="parent-rail">
        <DetailsDrawer
          open
          inline
          testId="inline-details-drawer"
          onOpenChange={vi.fn()}
          title="Выбранное значение"
          variant="peek"
        >
          <p>Содержимое правой панели</p>
        </DetailsDrawer>
      </div>,
    );

    const parent = screen.getByTestId('parent-rail');
    const drawer = within(parent).getByTestId('inline-details-drawer');
    expect(drawer.getAttribute('data-inline')).toBe('true');
    expect(drawer.querySelector('[data-details-drawer-header="true"]')).toBeTruthy();
    expect(within(drawer).getByText('Содержимое правой панели')).toBeTruthy();
  });

  it('uses modal focus, scroll lock, backdrop and dismiss guard behavior', async () => {
    const onOpenChange = vi.fn();
    const beforeClose = vi.fn().mockReturnValue(false);
    const opener = document.createElement('button');
    document.body.append(opener);
    opener.focus();
    const { unmount } = render(
      <DetailsDrawer
        open
        onOpenChange={onOpenChange}
        title="Изменить проверку"
        ariaLabel="Редактор проверки"
        modalType="modal"
        width={720}
        beforeClose={beforeClose}
      >
        <input aria-label="Название проверки" />
      </DetailsDrawer>,
    );

    const dialog = screen.getByRole('dialog', { name: 'Редактор проверки' });
    const backdrop = dialog.parentElement;
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(dialog.getAttribute('data-custom-width')).toBe('true');
    expect(dialog.hasAttribute('style')).toBe(false);
    expect(backdrop?.getAttribute('data-details-drawer-backdrop')).toBe('true');
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(true);
    await waitFor(() => {
      expect(document.activeElement).toBe(
        within(dialog).getByRole('button', { name: 'Закрыть панель' }),
      );
    });
    fireEvent.keyDown(document, { key: 'Tab', shiftKey: true });
    expect(document.activeElement).toBe(
      within(dialog).getByRole('textbox', { name: 'Название проверки' }),
    );
    fireEvent.keyDown(document, { key: 'Tab' });
    expect(document.activeElement).toBe(
      within(dialog).getByRole('button', { name: 'Закрыть панель' }),
    );

    fireEvent.click(dialog);
    expect(beforeClose).not.toHaveBeenCalled();
    fireEvent.click(backdrop!);
    fireEvent.keyDown(document, { key: 'Escape' });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Закрыть панель' }));

    expect(beforeClose.mock.calls.map(([reason]) => reason)).toEqual([
      'backdrop',
      'escape',
      'close-button',
    ]);
    expect(onOpenChange).not.toHaveBeenCalled();
    unmount();
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(false);
    await waitFor(() => expect(document.activeElement).toBe(opener));
    opener.remove();
  });

  it('keeps inline modal semantics without a viewport overlay or scroll lock', () => {
    const onOpenChange = vi.fn();
    render(
      <div data-testid="inline-modal-parent">
        <DetailsDrawer
          open
          inline
          onOpenChange={onOpenChange}
          title="Сведения записи"
          modalType="modal"
        >
          <p>Встроенные сведения</p>
        </DetailsDrawer>
      </div>,
    );

    const parent = screen.getByTestId('inline-modal-parent');
    const dialog = within(parent).getByRole('dialog', { name: 'Сведения записи' });
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(parent.querySelector('[data-details-drawer-backdrop="true"]')).toBeNull();
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(false);

    fireEvent.keyDown(document, { key: 'Escape' });
    expect(onOpenChange).toHaveBeenCalledWith(false);
  });

  it('uses modal alert semantics and can disable backdrop dismissal', () => {
    const onOpenChange = vi.fn();
    const beforeClose = vi.fn();
    render(
      <DetailsDrawer
        open
        onOpenChange={onOpenChange}
        title="Подтвердите действие"
        modalType="alert"
        closeOnBackdrop={false}
        beforeClose={beforeClose}
      >
        <p>Нужно подтвердить действие</p>
      </DetailsDrawer>,
    );

    const dialog = screen.getByRole('alertdialog', { name: 'Подтвердите действие' });
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(dialog.parentElement?.getAttribute('data-details-drawer-backdrop')).toBe('true');
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(true);

    fireEvent.click(dialog.parentElement!);
    expect(beforeClose).not.toHaveBeenCalled();
    expect(onOpenChange).not.toHaveBeenCalled();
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

  it('keeps a composed action bar outside the vertical scroll region', async () => {
    render(
      <DetailsDrawer
        open
        onOpenChange={vi.fn()}
        title="Проверка качества"
      >
        <p>Длинное содержимое</p>
        <DetailsDrawerActionBar>
          <button type="button">Сохранить изменения</button>
        </DetailsDrawerActionBar>
      </DetailsDrawer>,
    );

    const dialog = screen.getByRole('dialog', { name: 'Проверка качества' });
    const button = await within(dialog).findByRole('button', {
      name: 'Сохранить изменения',
    });
    const actionBar = button.closest('[data-details-drawer-action-bar="true"]');
    const drawerBody = dialog.querySelector('[data-details-drawer-body="true"]');
    const portal = dialog.querySelector(
      '[data-details-drawer-action-bar-portal="true"]',
    );

    expect(drawerBody?.contains(actionBar)).toBe(false);
    expect(portal?.contains(actionBar)).toBe(true);
    expect(actionBar?.getAttribute('data-sticky')).toBeNull();
    expect(actionBar?.getAttribute('data-edge-to-edge')).toBeNull();
    expect(actionBar?.getAttribute('data-portaled')).toBe('true');
  });
});
