import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { Heading } from '../elements';
import { Content } from './Content';
import { DetailPanel } from './DetailPanel';
import { SectionHeader } from './SectionHeader';

describe('shared container CSP contract', () => {
  it('moves public dynamic dimensions into generated classes', () => {
    const { container } = render(
      <>
        <Heading style={{ maxWidth: 320 }}>Заголовок</Heading>
        <SectionHeader title="Секция" maxWidth="48rem" />
        <Content maxWidth="60rem">Контент</Content>
        <DetailPanel
          id="details-panel"
          className="custom-details-panel"
          title="Детали"
          subtitle="Описание панели"
          actions={<button type="button">Действие</button>}
          width={460}
          minWidth={300}
          maxWidth="70vw"
        >
          Панель
        </DetailPanel>
      </>,
    );

    expect(container.querySelector('[style]')).toBeNull();
    expect(container.querySelectorAll('[class*="qa-csp-ds-"]')).toHaveLength(4);
    const panel = screen.getByRole('complementary', { name: 'Детали' });
    expect(panel.getAttribute('id')).toBe('details-panel');
    expect(panel.classList.contains('custom-details-panel')).toBe(true);
    expect(getComputedStyle(panel).getPropertyValue('--detail-panel-width').trim()).toBe('460px');
    expect(getComputedStyle(panel).getPropertyValue('--detail-panel-min-width').trim()).toBe('300px');
    expect(getComputedStyle(panel).getPropertyValue('--detail-panel-max-width').trim()).toBe('70vw');
    expect(screen.getByText('Описание панели')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Действие' })).toBeTruthy();
  });

  it('keeps the inline close action keyboard-native without managing focus or Escape', () => {
    const onClose = vi.fn();
    const opener = document.createElement('button');
    document.body.append(opener);
    opener.focus();
    const { unmount } = render(
      <DetailPanel title="Детали" onClose={onClose}>Панель</DetailPanel>,
    );

    const close = screen.getByRole('button', { name: 'Закрыть' });
    expect(document.activeElement).toBe(opener);
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(onClose).not.toHaveBeenCalled();
    fireEvent.click(close);

    expect(close.getAttribute('type')).toBe('button');
    expect(close.getAttribute('data-button-height')).toBe('auto');
    expect(close.getAttribute('data-button-width')).toBe('auto');
    expect(onClose).toHaveBeenCalledOnce();
    close.focus();
    unmount();
    expect(document.activeElement).not.toBe(opener);
    opener.remove();
  });

  it('does not render the close action when no close callback is provided', () => {
    render(<DetailPanel title="Только для чтения">Содержимое</DetailPanel>);

    expect(screen.getByRole('complementary', { name: 'Только для чтения' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Закрыть' })).toBeNull();
  });
});
