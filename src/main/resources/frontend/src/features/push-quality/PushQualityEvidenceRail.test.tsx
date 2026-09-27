import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { PushQualityEvidenceRail } from './PushQualityEvidenceRail';

const classNames = {
  rail: 'rail',
  header: 'header',
  eyebrow: 'eyebrow',
  scroll: 'scroll',
  footer: 'footer',
};

afterEach(() => {
  cleanup();
});

describe('PushQualityEvidenceRail', () => {
  it('owns modal focus, background scroll, focus trap, and Escape', async () => {
    const onClose = vi.fn();
    const view = render(
      <PushQualityEvidenceRail
        headingId="evidence-heading"
        focusKey="row-1:evaluator-1"
        eyebrow="Доказательства"
        title="Строка 1 × EVALUATOR_1"
        subtitle="Точный сохранённый результат"
        modal
        classNames={classNames}
        footer={<button type="button">Последнее действие</button>}
        onClose={onClose}
      >
        <button type="button">Первое действие</button>
      </PushQualityEvidenceRail>,
    );

    const dialog = screen.getByRole('dialog', {
      name: 'Строка 1 × EVALUATOR_1',
    });
    const heading = screen.getByRole('heading', {
      name: 'Строка 1 × EVALUATOR_1',
    });
    const lastAction = screen.getByRole('button', {
      name: 'Последнее действие',
    });

    await waitFor(() => expect(document.activeElement).toBe(heading));
    expect(dialog.getAttribute('data-details-drawer')).toBe('true');
    expect(dialog.getAttribute('data-modal-type')).toBe('modal');
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(document.querySelector('[data-details-drawer-backdrop]')).toBeTruthy();
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(true);

    fireEvent.keyDown(dialog, { key: 'Tab', shiftKey: true });
    expect(document.activeElement).toBe(lastAction);

    fireEvent.keyDown(dialog, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(1);

    view.unmount();
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(false);
  });

  it('keeps the desktop rail a labelled complementary landmark', async () => {
    render(
      <PushQualityEvidenceRail
        headingId="desktop-evidence-heading"
        focusKey="row-2:evaluator-2"
        title="Доказательства"
        subtitle="Строка 2 × EVALUATOR_2"
        modal={false}
        classNames={classNames}
        footer={<a href="/row/2">Открыть строку</a>}
        onClose={vi.fn()}
      >
        <p>Сохранённое evidence</p>
      </PushQualityEvidenceRail>,
    );

    const rail = screen.getByRole('complementary', {
      name: 'Доказательства',
    });
    await waitFor(() => expect(document.activeElement).toBe(
      screen.getByRole('heading', { name: 'Доказательства' }),
    ));
    expect(rail.getAttribute('data-details-drawer')).toBe('true');
    expect(rail.getAttribute('data-inline')).toBe('true');
    expect(document.querySelector('[data-details-drawer-backdrop]')).toBeNull();
    expect(rail.hasAttribute('aria-modal')).toBe(false);
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(false);
  });
});
