import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { DateField, isIsoDate } from './DateField';

describe('DateField', () => {
  afterEach(cleanup);

  it('uses an ISO calendar-date value with native locale presentation', () => {
    const onChange = vi.fn();
    render(
      <DateField
        label="Дата запуска"
        value="2026-08-23"
        onChange={onChange}
        min="2026-01-01"
        max="2026-12-31"
      />,
    );

    const input = screen.getByLabelText('Дата запуска') as HTMLInputElement;
    expect(input.type).toBe('date');
    expect(input.lang).toBe('ru');
    expect(input.value).toBe('2026-08-23');
    expect(input.min).toBe('2026-01-01');
    expect(input.max).toBe('2026-12-31');
    expect(input.getAttribute('aria-describedby')).toBeTruthy();

    fireEvent.change(input, { target: { value: '2026-09-01' } });
    expect(onChange).toHaveBeenLastCalledWith('2026-09-01');
    fireEvent.change(input, { target: { value: '' } });
    expect(onChange).toHaveBeenLastCalledWith(null);
  });

  it('reports invalid external and required values accessibly', () => {
    const { rerender } = render(
      <DateField label="Дата" value={'2026-02-30' as never} onChange={vi.fn()} />,
    );
    const input = screen.getByLabelText('Дата') as HTMLInputElement;
    expect(input.value).toBe('');
    expect(input.getAttribute('aria-invalid')).toBe('true');
    expect(screen.getByRole('alert').textContent).toContain('календарной датой');

    rerender(<DateField label="Дата" value={null} onChange={vi.fn()} required />);
    fireEvent.invalid(screen.getByLabelText(/Дата/));
    expect(screen.getByRole('alert').textContent).toBe('Укажите дату.');
  });

  it('validates leap years and calendar boundaries deterministically', () => {
    expect(isIsoDate('2024-02-29')).toBe(true);
    expect(isIsoDate('2026-02-29')).toBe(false);
    expect(isIsoDate('2026-13-01')).toBe(false);
    expect(isIsoDate('23.08.2026')).toBe(false);
  });
});
