import {
  cleanup,
  fireEvent,
  render,
  screen,
} from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { PushDevicePreview } from './PushDevicePreview';

afterEach(cleanup);

describe('PushDevicePreview', () => {
  it('counts graphemes and UTF-8 bytes without splitting emoji sequences', () => {
    render(
      <PushDevicePreview
        title="👨‍👩‍👧‍👦A"
        description="Привет"
        initialPlatform="ANDROID"
      />,
    );

    expect(screen.getByText(/Заголовок: 2 графем/)).toBeTruthy();
    expect(screen.getByText(/Текст: 6 графем · 12 байт UTF-8/))
      .toBeTruthy();
  });

  it('shows simulated truncation only for constrained layouts', () => {
    render(
      <PushDevicePreview
        title={'Очень длинный заголовок '.repeat(5)}
        description={'Длинный текст уведомления '.repeat(10)}
        initialPlatform="ANDROID"
      />,
    );

    expect(screen.getByRole('status')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Android, развёрнуто',
    }));
    expect(screen.queryByRole('status')).toBeNull();
    expect(screen.getByText(/не заменяет жёсткие ограничения провайдера/))
      .toBeTruthy();
  });
});
