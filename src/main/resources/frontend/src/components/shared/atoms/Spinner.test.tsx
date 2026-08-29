import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Spinner } from './Spinner';

describe('Spinner', () => {
  it('keeps arbitrary sizing CSP-safe and exposes one live status', () => {
    const { container } = render(<Spinner size={28} className="consumer-spinner" />);
    const spinner = screen.getByRole('status', { name: 'Загрузка' });

    expect(spinner.className).toContain('consumer-spinner');
    expect(spinner.className).toContain('qa-csp-ds-');
    expect(spinner.querySelectorAll('[aria-hidden="true"]')).toHaveLength(8);
    expect(container.querySelector('[style]')).toBeNull();
  });
});
