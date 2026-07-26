import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { FluentProvider, webLightTheme } from '@fluentui/react-components';
import { AppDateField } from './AppDateField';

describe('AppDateField', () => {
  it('renders a Russian-formatted, keyboard-editable date with an accessible label', () => {
    render(
      <FluentProvider theme={webLightTheme}>
        <AppDateField
          label="Дата запуска"
          value={new Date(2026, 6, 22)}
          onChange={vi.fn()}
          timezone="Europe/Moscow"
        />
      </FluentProvider>,
    );

    const input = screen.getByRole('combobox', { name: 'Дата запуска' });
    expect((input as HTMLInputElement).value).toBe('22.07.2026');
    expect(input.hasAttribute('readonly')).toBe(false);
    const calendarButton = screen.getByRole('button');
    const calendarButtonLabelId = calendarButton.getAttribute('aria-labelledby');
    expect(calendarButtonLabelId).toBeTruthy();
    expect(document.getElementById(calendarButtonLabelId!)?.textContent).toBeTruthy();
    expect(screen.getByText('Часовой пояс: Europe/Moscow')).toBeTruthy();
  });

  it('can hide the automatic timezone hint without changing date formatting', () => {
    render(
      <FluentProvider theme={webLightTheme}>
        <AppDateField
          label="Дата периода"
          value={new Date(2026, 6, 22)}
          onChange={vi.fn()}
          timezone="Europe/Moscow"
          showTimezoneHint={false}
        />
      </FluentProvider>,
    );

    expect((screen.getByRole('combobox', { name: 'Дата периода' }) as HTMLInputElement).value).toBe('22.07.2026');
    expect(screen.queryByText('Часовой пояс: Europe/Moscow')).toBeNull();
  });
});
