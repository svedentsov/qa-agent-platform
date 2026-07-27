import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {
  FluentProvider,
  Select,
  webLightTheme,
} from '@fluentui/react-components';
import { describe, expect, it } from 'vitest';
import { AppFilterField } from './AppFilterField';

describe('AppFilterField', () => {
  it('shows the description from the filter label and keeps it associated with the control', async () => {
    const user = userEvent.setup();
    const description = 'Описание выбранного фильтра.';

    render(
      <FluentProvider theme={webLightTheme}>
        <AppFilterField label="Итог" description={description}>
          <Select aria-label="Фильтр по итогу">
            <option>Все итоги</option>
          </Select>
        </AppFilterField>
      </FluentProvider>,
    );

    const label = screen.getByText('Итог');
    const control = screen.getByRole('combobox', { name: 'Фильтр по итогу' });
    const accessibleHintContent = document.querySelector('[data-app-filter-field-hint="true"]');
    const accessibleHint = accessibleHintContent?.parentElement;

    expect(accessibleHintContent?.textContent).toBe(description);
    expect(control.getAttribute('aria-describedby')).toBe(accessibleHint?.id);
    expect(screen.queryByRole('tooltip')).toBeNull();

    await user.hover(label);

    expect((await screen.findByRole('tooltip')).textContent).toBe(description);
  });
});
