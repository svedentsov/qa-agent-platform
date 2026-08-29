import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { TablePagination } from './TablePagination';

const globalTableStyles = readFileSync(join(process.cwd(), 'src/index.css'), 'utf8');

describe('TablePagination', () => {
  afterEach(() => {
    cleanup();
  });

  it('navigates between pages and disables unavailable directions', () => {
    const onPageChange = vi.fn();

    render(
      <TablePagination
        currentPage={1}
        totalPages={4}
        pageSize={20}
        selectedRowCount={0}
        totalRowCount={68}
        onPageChange={onPageChange}
        onPageSizeChange={vi.fn()}
      />,
    );

    expect(
      (screen.getByRole('button', { name: 'Перейти на первую страницу' }) as HTMLButtonElement).disabled,
    ).toBe(true);
    expect(
      (screen.getByRole('button', { name: 'Перейти на предыдущую страницу' }) as HTMLButtonElement).disabled,
    ).toBe(true);
    expect(
      screen
        .getByRole('button', { name: 'Перейти на следующую страницу' })
        .closest('[data-table-pagination-navigation="true"]'),
    ).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Перейти на следующую страницу' }));
    fireEvent.click(screen.getByRole('button', { name: 'Перейти на последнюю страницу' }));

    expect(onPageChange).toHaveBeenNthCalledWith(1, 2);
    expect(onPageChange).toHaveBeenNthCalledWith(2, 4);
  });

  it('replaces the row range with selection actions', () => {
    const onSelectCurrentPage = vi.fn();
    const onSelectAllRows = vi.fn();
    const onClearSelection = vi.fn();

    render(
      <TablePagination
        currentPage={2}
        totalPages={4}
        pageSize={20}
        selectedRowCount={3}
        selectedCurrentPageRowCount={3}
        currentPageRowCount={20}
        totalRowCount={68}
        onPageChange={vi.fn()}
        onPageSizeChange={vi.fn()}
        onSelectCurrentPage={onSelectCurrentPage}
        onSelectAllRows={onSelectAllRows}
        onClearSelection={onClearSelection}
      />,
    );

    const selectionButton = screen.getByRole('button', {
      name: 'Управление выбором: Выбрано 3 из 68',
    });
    expect(selectionButton).toBeTruthy();
    expect(selectionButton.querySelector('svg')).toBeNull();
    expect(screen.queryByText('Показано 21-40 из 68')).toBeNull();
    expect(screen.getByText('Страница 2 из 4')).toBeTruthy();
    expect(screen.queryByRole('combobox')).toBeNull();
    expect(screen.queryByRole('spinbutton')).toBeNull();

    fireEvent.click(selectionButton);
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Выбрать все на текущей странице (20)',
    }));
    expect(onSelectCurrentPage).toHaveBeenCalledOnce();

    fireEvent.click(selectionButton);
    fireEvent.click(screen.getByRole('menuitem', {
      name: 'Выбрать все строки (68)',
    }));
    expect(onSelectAllRows).toHaveBeenCalledOnce();

    fireEvent.click(selectionButton);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Снять выбор' }));
    expect(onClearSelection).toHaveBeenCalledOnce();
    expect(screen.queryByRole('menu')).toBeNull();
  });

  it('shows the current row range when nothing is selected', () => {
    const onPageSizeChange = vi.fn();

    render(
      <TablePagination
        currentPage={4}
        totalPages={4}
        pageSize={20}
        selectedRowCount={0}
        totalRowCount={68}
        onPageChange={vi.fn()}
        onPageSizeChange={onPageSizeChange}
      />,
    );

    const rangeButton = screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 61-68 из 68',
    });
    expect(rangeButton).toBeTruthy();
    expect(rangeButton.querySelector('svg')).toBeNull();
    expect(rangeButton.getAttribute('aria-controls')).toBeNull();

    fireEvent.click(rangeButton);
    const controlledMenuId = rangeButton.getAttribute('aria-controls');
    expect(controlledMenuId).toBeTruthy();
    expect(document.getElementById(controlledMenuId ?? '')).toBeTruthy();
    expect(screen.getByRole('menu')).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: '20 строк' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: '50 строк' })).toBeTruthy();
    expect(screen.getByText('Все строки')).toBeTruthy();

    fireEvent.click(screen.getByRole('menuitem', { name: '100 строк' }));
    expect(onPageSizeChange).toHaveBeenCalledWith(100);
    expect(screen.queryByRole('menu')).toBeNull();
    expect(rangeButton.getAttribute('aria-controls')).toBeNull();
  });

  it('can render a compact row range without the descriptive prefix', () => {
    render(
      <TablePagination
        currentPage={2}
        totalPages={4}
        pageSize={20}
        showSummaryLabel={false}
        selectedRowCount={0}
        totalRowCount={68}
        onPageChange={vi.fn()}
        onPageSizeChange={vi.fn()}
      />,
    );

    expect(screen.getByText('21-40 из 68')).toBeTruthy();
    expect(screen.queryByText('Показано 21-40 из 68')).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: 21-40 из 68',
    })).toBeTruthy();
  });

  it('shows all rows from the summary menu', () => {
    const onPageSizeChange = vi.fn();

    render(
      <TablePagination
        currentPage={1}
        totalPages={4}
        pageSize={20}
        selectedRowCount={0}
        totalRowCount={68}
        onPageChange={vi.fn()}
        onPageSizeChange={onPageSizeChange}
      />,
    );

    fireEvent.click(screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 1-20 из 68',
    }));
    expect(screen.getByRole('menuitem', { name: '10 строк' })).toBeTruthy();
    fireEvent.click(screen.getByRole('menuitem', { name: 'Все строки' }));
    expect(onPageSizeChange).toHaveBeenLastCalledWith(68);
    expect(screen.queryByRole('combobox')).toBeNull();
  });

  it('keeps a configured page size selected for a short table', () => {
    render(
      <TablePagination
        currentPage={1}
        totalPages={1}
        pageSize={50}
        pageSizeOptions={[50, 100, 200]}
        selectedRowCount={0}
        totalRowCount={29}
        onPageChange={vi.fn()}
        onPageSizeChange={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 1-29 из 29',
    }));

    expect(screen.getByRole('menuitem', { name: '50 строк' }).className)
      .toContain('rangeMenuItemSelected');
    expect(screen.getByRole('menuitem', { name: 'Все строки' }).className)
      .not.toContain('rangeMenuItemSelected');
  });

  it('can hide the all-rows option when the backend has a page-size limit', () => {
    render(
      <TablePagination
        currentPage={1}
        totalPages={3}
        pageSize={200}
        pageSizeOptions={[50, 100, 200]}
        showAllRowsOption={false}
        selectedRowCount={0}
        totalRowCount={500}
        onPageChange={vi.fn()}
        onPageSizeChange={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 1-200 из 500',
    }));

    expect(screen.queryByRole('menuitem', { name: 'Все строки' })).toBeNull();
    expect(screen.getByRole('menuitem', { name: '200 строк' })).toBeTruthy();
  });

  it('renders numbered navigation with a separate page-size selector', () => {
    const onPageChange = vi.fn();
    const onPageSizeChange = vi.fn();

    render(
      <TablePagination
        currentPage={1}
        totalPages={36}
        pageSize={10}
        pageSizeOptions={[10, 20, 50]}
        showSummaryLabel={false}
        variant="numbered"
        selectedRowCount={0}
        totalRowCount={358}
        onPageChange={onPageChange}
        onPageSizeChange={onPageSizeChange}
      />,
    );

    const navigation = screen.getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    });
    expect(navigation.getAttribute('data-table-pagination-navigation')).toBe('true');
    expect(navigation.closest('[data-table-pagination-variant="numbered"]'))
      .toBeTruthy();
    expect((screen.getByRole('button', {
      name: 'Перейти на предыдущую страницу',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect(screen.getByRole('button', { name: 'Страница 1' })
      .getAttribute('aria-current')).toBe('page');
    expect(screen.getByRole('button', { name: 'Страница 2' })).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Страница 36' })).toBeTruthy();
    expect(screen.getByText('…')).toBeTruthy();
    expect(screen.getByText('1-10 из 358')).toBeTruthy();
    expect(screen.queryByText('Страница 1 из 36')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Страница 2' }));
    fireEvent.click(screen.getByRole('button', {
      name: 'Перейти на следующую страницу',
    }));
    fireEvent.click(screen.getByRole('button', { name: 'Страница 36' }));
    expect(onPageChange).toHaveBeenNthCalledWith(1, 2);
    expect(onPageChange).toHaveBeenNthCalledWith(2, 2);
    expect(onPageChange).toHaveBeenNthCalledWith(3, 36);

    fireEvent.click(screen.getByRole('button', {
      name: 'Изменить количество строк на странице: 10',
    }));
    expect(screen.getByRole('menuitem', { name: '10' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: '20' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Все' })).toBeTruthy();
    fireEvent.click(screen.getByRole('menuitem', { name: '20' }));
    expect(onPageSizeChange).toHaveBeenCalledWith(20);
  });

  it('renders numbered navigation in a header and opens page size from the range', () => {
    const onPageSizeChange = vi.fn();

    render(
      <TablePagination
        currentPage={1}
        totalPages={36}
        pageSize={10}
        pageSizeOptions={[10, 20, 50]}
        showSummaryLabel={false}
        variant="numbered"
        placement="header"
        selectedRowCount={0}
        totalRowCount={358}
        onPageChange={vi.fn()}
        onPageSizeChange={onPageSizeChange}
      />,
    );

    const rangeButton = screen.getByRole('button', {
      name: 'Изменить количество отображаемых строк: 1-10 из 358',
    });
    const pagination = rangeButton.closest('[data-table-pagination="true"]');
    expect(pagination?.getAttribute('data-table-pagination-placement')).toBe('header');
    expect(pagination?.querySelector('[data-table-pagination-layout="header"]'))
      .toBeTruthy();
    expect(rangeButton.closest('[data-table-pagination-placement="header"]'))
      .toBeTruthy();
    expect(rangeButton.querySelector('sup')?.textContent).toBe('1-10 из 358');
    expect(screen.queryByText('Строк на странице')).toBeNull();
    expect(screen.queryByRole('button', {
      name: 'Изменить количество строк на странице: 10',
    })).toBeNull();
    expect(screen.getByRole('button', { name: 'Страница 3' })).toBeTruthy();

    fireEvent.click(rangeButton);
    expect(screen.getByRole('menuitem', { name: '10 строк' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: '20 строк' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Все строки' })).toBeTruthy();
    fireEvent.click(screen.getByRole('menuitem', { name: '20 строк' }));
    expect(onPageSizeChange).toHaveBeenCalledWith(20);
  });

  it('keeps five compact navigation slots at the first and last page', () => {
    const pagination = (currentPage: number, totalPages = 36) => (
      <TablePagination
        currentPage={currentPage}
        totalPages={totalPages}
        pageSize={10}
        pageSizeOptions={[10, 20, 50]}
        showSummaryLabel={false}
        variant="numbered"
        placement="header"
        selectedRowCount={0}
        totalRowCount={358}
        onPageChange={vi.fn()}
        onPageSizeChange={vi.fn()}
      />
    );
    const view = render(pagination(1));
    const visibleItems = () => Array.from(view.container.querySelector(
      '[data-table-pagination-pages="true"]',
    )?.children ?? []).map(item => item.textContent);

    expect(visibleItems()).toEqual(['1', '2', '3', '…', '36']);

    view.rerender(pagination(3, 6));
    expect(visibleItems()).toEqual(['1', '2', '3', '…', '6']);

    view.rerender(pagination(4, 6));
    expect(visibleItems()).toEqual(['1', '…', '4', '5', '6']);

    view.rerender(pagination(18));
    expect(visibleItems()).toEqual(['1', '…', '18', '…', '36']);

    view.rerender(pagination(36));
    expect(visibleItems()).toEqual(['1', '…', '34', '35', '36']);
  });

  it('applies a page-specific footer class', () => {
    render(
      <TablePagination
        className="knowledge-footer"
        currentPage={1}
        totalPages={1}
        pageSize={20}
        selectedRowCount={0}
        totalRowCount={0}
        onPageChange={vi.fn()}
        onPageSizeChange={vi.fn()}
      />,
    );

    expect(
      screen.getByRole('navigation', { name: 'Навигация по страницам таблицы' }).classList.contains('knowledge-footer'),
    ).toBe(true);
    expect(document.querySelector('[data-table-pagination-summary="true"]')).toBeTruthy();
  });

  it('reuses the global inset press contract for table navigation buttons', () => {
    expect(globalTableStyles).toContain(
      "[data-table-pagination-navigation='true'] button",
    );
    expect(globalTableStyles).toMatch(
      /\[data-table-pagination-navigation='true'\]\s+button[^\{]*:active\s*\{/s,
    );
    expect(globalTableStyles).toContain(
      'box-shadow: var(--control-inset-shadow);',
    );
    expect(globalTableStyles).toMatch(
      /\[data-table-pagination-navigation='true'\]\s+button[^\{]*\{[^}]*transform:\s*none;/s,
    );
  });
});
