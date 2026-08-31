import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DataToolsPage } from './DataToolsPage';

const mocks = vi.hoisted(() => ({
  setTitle: vi.fn(),
  writeText: vi.fn().mockResolvedValue(undefined),
}));

vi.mock('../../../state/usePageTitleStore', () => ({
  usePageTitleStore: (selector: (state: { setTitle: typeof mocks.setTitle }) => unknown) => (
    selector({ setTitle: mocks.setTitle })
  ),
}));

vi.mock('../components/RagTestDataGenerator', () => ({
  RagTestDataGenerator: () => <div>RAG workspace</div>,
}));

vi.mock('../components/PiiAnonymizer', () => ({
  PiiAnonymizer: () => <div>PII workspace</div>,
}));

vi.mock('../components/ConversationalDataGenerator', () => ({
  ConversationalDataGenerator: () => <div>Dataset workspace</div>,
}));

describe('DataToolsPage platform UI migration', () => {
  beforeEach(() => {
    window.localStorage.clear();
    mocks.setTitle.mockClear();
    mocks.writeText.mockClear();
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText: mocks.writeText },
    });
  });

  afterEach(cleanup);

  it('renders the platform page header/action and preserves tool switching', async () => {
    const user = userEvent.setup();
    render(<DataToolsPage />);

    expect(screen.getByRole('heading', { level: 1, name: 'Инструменты работы с данными' })).toBeTruthy();
    expect(screen.getByText('RAG workspace')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: /PII smoke check/ }));
    expect(screen.getByText('PII workspace')).toBeTruthy();
    expect(mocks.setTitle).toHaveBeenCalledWith('Обезличивание PII');
  });

  it('copies the same user-facing summary without inline fallback styles', async () => {
    render(<DataToolsPage />);

    fireEvent.click(screen.getByRole('button', { name: 'Скопировать сводку' }));
    await waitFor(() => expect(mocks.writeText).toHaveBeenCalledTimes(1));
    expect(mocks.writeText.mock.calls[0][0]).toContain('Инструменты данных: Генератор RAG-сценариев');
    expect(screen.getByRole('button', { name: 'Сводка скопирована' })).toBeTruthy();
  });
});
