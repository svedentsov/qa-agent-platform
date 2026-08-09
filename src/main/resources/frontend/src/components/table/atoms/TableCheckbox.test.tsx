import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { TableCheckbox } from './TableCheckbox';

describe('TableCheckbox', () => {
  it('exposes its accessible name to assistive technology', () => {
    render(<TableCheckbox ariaLabel="Выбрать строку TOV_TITLE_LENGTH" />);

    expect(screen.getByRole('checkbox', {
      name: 'Выбрать строку TOV_TITLE_LENGTH',
    })).toBeTruthy();
  });
});
