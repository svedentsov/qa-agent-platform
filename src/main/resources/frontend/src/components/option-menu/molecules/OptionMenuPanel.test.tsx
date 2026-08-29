import {
  fireEvent,
  render,
  screen,
  within,
} from '@testing-library/react';
import { useState } from 'react';
import { describe, expect, it } from 'vitest';
import { OptionMenuPanel } from './OptionMenuPanel';

const OPTIONS = [
  { value: 'ready', label: 'Готово', count: 1_245, countTone: 'success' },
  { value: 'failed', label: 'Ошибка', count: 7, countTone: 'danger' },
] as const;

const Harness = () => {
  const [value, setValue] = useState('ready');
  return (
    <OptionMenuPanel
      label="Статус"
      ariaLabel="Выбор статуса"
      options={OPTIONS}
      selectedValues={[value]}
      selectionRole="radio"
      optionsRole="radiogroup"
      resetLabel="Все статусы"
      resetSelected={false}
      onReset={() => setValue('')}
      onSelect={setValue}
    />
  );
};

describe('OptionMenuPanel', () => {
  it('renders the global option rows with selection and count metadata', () => {
    render(<Harness />);

    const panel = screen.getByRole('radiogroup', {
      name: 'Выбор статуса',
    });
    const ready = within(panel).getByRole('radio', { name: 'Готово' });
    const failed = within(panel).getByRole('radio', { name: 'Ошибка' });

    expect(ready.getAttribute('aria-checked')).toBe('true');
    expect(within(ready).getByTitle(/Всего записей:/)
      .textContent?.replace(/\s/g, '')).toBe('1245');
    expect(within(ready).getByTitle(/Всего записей:/)
      .getAttribute('data-tone')).toBe('success');

    fireEvent.click(failed);
    expect(failed.getAttribute('aria-checked')).toBe('true');
    fireEvent.click(screen.getByRole('button', { name: 'Все статусы' }));
    expect(failed.getAttribute('aria-checked')).toBe('false');
  });

  it('keeps keyboard movement inside the option layer', () => {
    render(<Harness />);

    const ready = screen.getByRole('radio', { name: 'Готово' });
    const failed = screen.getByRole('radio', { name: 'Ошибка' });
    ready.focus();
    fireEvent.keyDown(ready, { key: 'ArrowDown' });
    expect(document.activeElement).toBe(failed);
    fireEvent.keyDown(failed, { key: 'Home' });
    expect(document.activeElement).toBe(ready);
  });
});

