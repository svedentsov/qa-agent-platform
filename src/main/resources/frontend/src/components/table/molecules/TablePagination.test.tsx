import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { TablePagination } from './TablePagination';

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
      name: 'Управление выбором: 3 из 68 строк выбрано',
    });
    expect(selectionButton).toBeTruthy();
    expect(selectionButton.querySelector('svg')).toBeNull();
    expect(screen.queryByText('21–40 из 68 строк показано')).toBeNull();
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
      name: 'Изменить количество отображаемых строк: 61–68 из 68 строк показано',
    });
    expect(rangeButton).toBeTruthy();
    expect(rangeButton.querySelector('svg')).toBeNull();

    fireEvent.click(rangeButton);
    expect(screen.getByRole('menu')).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: '20 строк' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: '50 строк' })).toBeTruthy();
    expect(screen.getByText('Все строки')).toBeTruthy();

    fireEvent.click(screen.getByRole('menuitem', { name: '100 строк' }));
    expect(onPageSizeChange).toHaveBeenCalledWith(100);
    expect(screen.queryByRole('menu')).toBeNull();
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
      name: 'Изменить количество отображаемых строк: 1–20 из 68 строк показано',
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
      name: 'Изменить количество отображаемых строк: 1–29 из 29 строк показано',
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
      name: 'Изменить количество отображаемых строк: 1–200 из 500 строк показано',
    }));

    expect(screen.queryByRole('menuitem', { name: 'Все строки' })).toBeNull();
    expect(screen.getByRole('menuitem', { name: '200 строк' })).toBeTruthy();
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
});
