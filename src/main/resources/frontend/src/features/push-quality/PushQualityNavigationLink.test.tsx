import { createEvent, fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';

describe('PushQualityNavigationLink', () => {
  it('keeps ordinary left clicks inside the SPA', () => {
    const onNavigate = vi.fn();
    render(
      <PushQualityNavigationLink href="#target" onNavigate={onNavigate}>
        Перейти
      </PushQualityNavigationLink>,
    );

    const link = screen.getByRole('link', { name: 'Перейти' });
    const event = createEvent.click(link, { button: 0 });
    fireEvent(link, event);

    expect(onNavigate).toHaveBeenCalledTimes(1);
    expect(event.defaultPrevented).toBe(true);
  });

  it.each([
    ['Ctrl', { ctrlKey: true }],
    ['Shift', { shiftKey: true }],
    ['middle', { button: 1 }],
  ])('leaves %s navigation to the browser', (_label, init) => {
    const onNavigate = vi.fn();
    render(
      <PushQualityNavigationLink href="#target" onNavigate={onNavigate}>
        Перейти
      </PushQualityNavigationLink>,
    );

    const link = screen.getByRole('link', { name: 'Перейти' });
    const event = createEvent.click(link, init);
    fireEvent(link, event);

    expect(onNavigate).not.toHaveBeenCalled();
    expect(event.defaultPrevented).toBe(false);
    event.preventDefault();
  });

  it('leaves an explicit new-tab click to the browser', () => {
    const onNavigate = vi.fn();
    render(
      <PushQualityNavigationLink
        href="/target"
        target="_blank"
        rel="noopener noreferrer"
        onNavigate={onNavigate}
      >
        Открыть в новой вкладке
      </PushQualityNavigationLink>,
    );

    const link = screen.getByRole('link', { name: 'Открыть в новой вкладке' });
    const event = createEvent.click(link, { button: 0 });
    fireEvent(link, event);

    expect(onNavigate).not.toHaveBeenCalled();
    expect(event.defaultPrevented).toBe(false);
  });
});
