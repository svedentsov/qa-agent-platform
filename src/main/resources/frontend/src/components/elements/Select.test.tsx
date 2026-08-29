import React, { createRef } from 'react';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Select } from './Select';

const options = [
  { value: 'active', label: 'Активные проверки' },
  { value: 'archived', label: 'Архивные проверки', disabled: true },
  { value: 'long', label: 'Очень длинное название набора результатов проверки качества' },
];

afterEach(cleanup);

describe('Select', () => {
  it('preserves native form semantics, placeholder and disabled options', () => {
    const ref = createRef<HTMLSelectElement>();
    const onChange = vi.fn();
    const { container } = render(
      <form>
        <Select
          ref={ref}
          aria-label="Статус проверки"
          name="status"
          placeholder="Выберите статус"
          placeholderDisabled
          defaultValue="active"
          options={options}
          onChange={onChange}
        />
      </form>,
    );

    const select = screen.getByRole('combobox', { name: 'Статус проверки' }) as HTMLSelectElement;
    const renderedOptions = within(select).getAllByRole('option') as HTMLOptionElement[];

    expect(ref.current).toBe(select);
    expect(renderedOptions[0].disabled).toBe(true);
    expect(renderedOptions[2].disabled).toBe(true);
    expect(new FormData(container.querySelector('form')!).get('status')).toBe('active');

    fireEvent.change(select, { target: { value: 'long' } });
    expect(onChange).toHaveBeenCalledOnce();
    expect(select.value).toBe('long');
  });

  it('connects description and error content without replacing caller aria ids', () => {
    render(
      <>
        <span id="policy-help">Внешняя политика</span>
        <Select
          aria-label="Профиль оценки"
          aria-describedby="policy-help"
          options={options}
          description="Профиль определяет набор проверок."
          errorMessage="Выберите доступный профиль."
        />
      </>,
    );

    const select = screen.getByRole('combobox', { name: 'Профиль оценки' });
    const description = screen.getByText('Профиль определяет набор проверок.');
    const error = screen.getByRole('alert');
    const describedBy = select.getAttribute('aria-describedby')?.split(' ') ?? [];

    expect(select.getAttribute('aria-invalid')).toBe('true');
    expect(select.getAttribute('aria-errormessage')).toBe(error.id);
    expect(describedBy).toEqual(expect.arrayContaining(['policy-help', description.id, error.id]));
    expect(select.hasAttribute('style')).toBe(false);
  });

  it('keeps explicit aria-invalid values and the complete long option label', () => {
    render(
      <Select
        aria-label="Набор данных"
        aria-invalid={false}
        error
        options={options}
        defaultValue="long"
      />,
    );

    const select = screen.getByRole('combobox', { name: 'Набор данных' });
    expect(select.getAttribute('aria-invalid')).toBe('false');
    expect(within(select).getByRole('option', {
      name: 'Очень длинное название набора результатов проверки качества',
    })).not.toBeNull();
  });
});
