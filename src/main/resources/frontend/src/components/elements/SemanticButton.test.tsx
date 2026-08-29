import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { SemanticButton } from './SemanticButton';

afterEach(cleanup);

describe('SemanticButton', () => {
  it('preserves native semantics without imposing the standard button height', () => {
    render(<SemanticButton aria-pressed="false">Ячейка матрицы</SemanticButton>);

    const button = screen.getByRole('button', { name: 'Ячейка матрицы' });
    expect(button.getAttribute('type')).toBe('button');
    expect(button.getAttribute('aria-pressed')).toBe('false');
    expect(button.getAttribute('data-button-height')).toBe('auto');
  });
});
