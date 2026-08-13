import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { FluentProvider, webLightTheme } from '@fluentui/react-components';
import { useRef, useState, type ReactNode } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { AppDataGrid } from './AppDataGrid';
import { AppDetailsDrawer } from './AppDetailsDrawer';
import { AppDialog } from './AppDialog';
import { AppPageHeader } from './AppPageHeader';
import { AppPageState } from './AppPageState';

const renderFluent = (node: ReactNode) => render(
  <FluentProvider theme={webLightTheme}>{node}</FluentProvider>,
);

describe('Fluent application adapters', () => {
  it('renders a single page-level heading', () => {
    renderFluent(
      <AppPageHeader
        title="Пользователи"
        eyebrow="Администрирование"
        description="Управление доступом"
        actions={<button type="button">Добавить</button>}
      />,
    );

    const heading = screen.getByRole('heading', { level: 1, name: 'Пользователи' });
    const header = heading.closest('header');

    expect(heading).toBeTruthy();
    expect(header?.getAttribute('data-app-page-header')).toBe('true');
    expect(header?.getAttribute('data-page-header-layout')).toBe('stacked');
    expect(header?.querySelector('[data-app-page-header-leading="true"]')).toBeTruthy();
    expect(heading.getAttribute('data-app-page-header-title')).toBe('true');
    expect(screen.getByText('Администрирование').getAttribute('data-app-page-header-meta')).toBe('true');
    expect(screen.getByText('Управление доступом').getAttribute('data-app-page-header-meta')).toBe('true');
    expect(screen.getByRole('button', { name: 'Добавить' }).closest('[data-app-page-header-actions="true"]')).toBeTruthy();
    expect(screen.getByText('Управление доступом').parentElement?.getAttribute('title')).toBe('Управление доступом');
  });

  it('enables the shared compact header layout explicitly', () => {
    renderFluent(
      <AppPageHeader
        compact
        title="Аудит"
        description="Хронология действий пользователей"
      />,
    );

    const header = screen.getByRole('banner');
    expect(header.getAttribute('data-app-page-header')).toBe('true');
    expect(header.getAttribute('data-page-header-layout')).toBe('compact');
  });

  it('announces loading and renders recoverable errors', () => {
    const { rerender } = renderFluent(<AppPageState kind="loading" title="Загрузка аудита" />);
    expect(screen.getByRole('status').textContent).toContain('Загрузка аудита');

    rerender(
      <FluentProvider theme={webLightTheme}>
        <AppPageState kind="error" title="Ошибка аудита" actionLabel="Повторить" onAction={vi.fn()} />
      </FluentProvider>,
    );
    expect(screen.getByText('Ошибка аудита')).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Повторить' }) as HTMLButtonElement).disabled).toBe(false);
  });

  it('renders semantic grid headers and bounded pagination', async () => {
    const user = userEvent.setup();
    const items = Array.from({ length: 55 }, (_, index) => ({ id: index + 1, name: `Агент ${index + 1}` }));
    renderFluent(
      <AppDataGrid
        ariaLabel="Каталог агентов"
        items={items}
        getRowId={(item) => item.id}
        pageSize={25}
        columns={[
          {
            columnId: 'name',
            label: 'Название',
            renderCell: (item) => item.name,
            compare: (left, right) => left.name.localeCompare(right.name),
          },
        ]}
      />,
    );

    const grid = screen.getByRole('grid', { name: 'Каталог агентов' });
    expect(within(grid).getByRole('columnheader', { name: /Название/ })).toBeTruthy();
    expect(within(grid).getAllByRole('row')).toHaveLength(26);
    const firstCell = within(grid).getAllByRole('gridcell')[0];
    fireEvent.mouseEnter(firstCell);
    expect(firstCell.getAttribute('title')).toBe(items[0].name);
    expect(screen.getByText('1–25 из 55')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Следующая страница' }));
    expect(screen.getByText('26–50 из 55')).toBeTruthy();
    expect(screen.getByText('Агент 26')).toBeTruthy();
  });

  it('closes dialogs with Escape and drawers with an accessible close button', async () => {
    const user = userEvent.setup();
    const onDialogChange = vi.fn();
    const onDrawerChange = vi.fn();
    const dialogView = renderFluent(
      <AppDialog open onOpenChange={onDialogChange} title="Подтверждение">
        Последствия операции
      </AppDialog>,
    );

    expect(screen.getByRole('dialog', { name: 'Подтверждение' })).toBeTruthy();
    await user.keyboard('{Escape}');
    expect(onDialogChange).toHaveBeenCalledWith(false);
    dialogView.unmount();

    renderFluent(
      <AppDetailsDrawer open onOpenChange={onDrawerChange} title="Детали события">
        Содержимое события
      </AppDetailsDrawer>,
    );
    expect(screen.getByRole('dialog', { name: 'Детали события' })).toBeTruthy();
    await user.click(screen.getByRole('button', { name: 'Закрыть панель' }));
    expect(onDrawerChange).toHaveBeenCalledWith(false);
  });

  it('restores focus to scoped dialog and drawer triggers after close', async () => {
    const user = userEvent.setup();
    const Harness = () => {
      const [dialogOpen, setDialogOpen] = useState(false);
      const [drawerOpen, setDrawerOpen] = useState(false);
      return (
        <div className="fluent-migration-scope">
          <button type="button" onClick={() => setDialogOpen(true)}>Открыть подтверждение</button>
          <AppDialog open={dialogOpen} onOpenChange={setDialogOpen} title="Подтверждение">
            Последствия операции
          </AppDialog>
          <button type="button" onClick={() => setDrawerOpen(true)}>Открыть детали</button>
          <AppDetailsDrawer open={drawerOpen} onOpenChange={setDrawerOpen} title="Детали события">
            Содержимое события
          </AppDetailsDrawer>
        </div>
      );
    };

    renderFluent(<Harness />);

    const dialogTrigger = screen.getByRole('button', { name: 'Открыть подтверждение' });
    await user.click(dialogTrigger);
    await user.keyboard('{Escape}');
    await waitFor(() => expect(document.activeElement).toBe(dialogTrigger));

    const drawerTrigger = screen.getByRole('button', { name: 'Открыть детали' });
    await user.click(drawerTrigger);
    await user.click(screen.getByRole('button', { name: 'Закрыть панель' }));
    await waitFor(() => expect(document.activeElement).toBe(drawerTrigger));
  });

  it('can restore drawer focus to an updated contextual target', async () => {
    const user = userEvent.setup();
    const Harness = () => {
      const [open, setOpen] = useState(false);
      const [target, setTarget] = useState<'first' | 'second'>('first');
      const firstRef = useRef<HTMLButtonElement>(null);
      const secondRef = useRef<HTMLButtonElement>(null);
      return (
        <div className="fluent-migration-scope">
          <button ref={firstRef} type="button" onClick={() => setOpen(true)}>Первая проверка</button>
          <button ref={secondRef} type="button">Вторая проверка</button>
          <AppDetailsDrawer
            open={open}
            onOpenChange={setOpen}
            title="Детали проверки"
            restoreFocusTarget={() => (
              target === 'second' ? secondRef.current : firstRef.current
            )}
          >
            <button type="button" onClick={() => setTarget('second')}>Следующая проверка</button>
          </AppDetailsDrawer>
        </div>
      );
    };

    renderFluent(<Harness />);
    await user.click(screen.getByRole('button', { name: 'Первая проверка' }));
    await user.click(screen.getByRole('button', { name: 'Следующая проверка' }));
    await user.click(screen.getByRole('button', { name: 'Закрыть панель' }));

    await waitFor(() => expect(document.activeElement).toBe(
      screen.getByRole('button', { name: 'Вторая проверка' }),
    ));
  });
});
