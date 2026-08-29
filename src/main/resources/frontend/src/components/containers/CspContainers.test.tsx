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
        <DetailPanel title="Детали" width={460} minWidth={300} maxWidth="70vw">
          Панель
        </DetailPanel>
      </>,
    );

    expect(container.querySelector('[style]')).toBeNull();
    expect(container.querySelectorAll('[class*="qa-csp-ds-"]')).toHaveLength(4);
    expect(screen.getByRole('complementary', { name: 'Детали' })).toBeTruthy();
  });

  it('keeps the inline detail panel close action keyboard-native', () => {
    const onClose = vi.fn();
    render(<DetailPanel title="Детали" onClose={onClose}>Панель</DetailPanel>);

    const close = screen.getByRole('button', { name: 'Закрыть' });
    fireEvent.click(close);

    expect(close.getAttribute('type')).toBe('button');
    expect(close.getAttribute('data-button-height')).toBe('auto');
    expect(onClose).toHaveBeenCalledOnce();
  });
});
