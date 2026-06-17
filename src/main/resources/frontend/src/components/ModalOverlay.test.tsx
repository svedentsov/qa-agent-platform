import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ModalOverlay } from './ModalOverlay';

describe('ModalOverlay', () => {
  afterEach(() => {
    cleanup();
    document.body.style.overflow = '';
  });

  it('renders through document.body so parent stacking contexts cannot cover the backdrop', () => {
    const { container } = render(
      <div style={{ position: 'relative', zIndex: 10 }}>
        <ModalOverlay isOpen onClose={vi.fn()} title="Spaces">
          <div>Modal content</div>
        </ModalOverlay>
      </div>
    );

    const dialog = screen.getByRole('dialog', { name: 'Spaces' });

    expect(container.contains(dialog)).toBe(false);
    expect(dialog.parentElement).toBe(document.body);
    expect(screen.getByText('Modal content')).toBeTruthy();
  });
});
