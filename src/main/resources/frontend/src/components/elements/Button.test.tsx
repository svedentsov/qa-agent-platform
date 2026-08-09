import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Button } from './Button';

describe('Button', () => {
  it('maps migration appearances to the shared variants without leaking attributes', () => {
    render(<Button appearance="primary">Сохранить</Button>);

    const button = screen.getByRole('button', { name: 'Сохранить' });
    expect(button.className).toContain('buttonPrimary');
    expect(button.hasAttribute('appearance')).toBe(false);
  });

  it('supports the legacy after icon position through the shared component', () => {
    render(
      <Button
        appearance="subtle"
        icon={<span data-testid="button-icon" />}
        iconPosition="after"
      >
        Назад
      </Button>,
    );

    const button = screen.getByRole('button', { name: 'Назад' });
    expect(button.className).toContain('buttonGhost');
    expect(button.lastElementChild).toBe(screen.getByTestId('button-icon'));
  });
});
