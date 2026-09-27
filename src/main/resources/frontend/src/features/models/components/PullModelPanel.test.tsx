import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as modelsApi from '../api/modelsApi';
import toast from 'react-hot-toast';
import { PullModelPanel } from './PullModelPanel';

vi.mock('../api/modelsApi', () => ({
    pullModel: vi.fn(),
}));

vi.mock('react-hot-toast', () => ({
    default: {
        success: vi.fn(),
        error: vi.fn(),
    },
}));

describe('PullModelPanel', () => {
    afterEach(cleanup);

    beforeEach(() => {
        vi.clearAllMocks();
    });

    const renderPanel = (onClose = vi.fn(), onPullStarted = vi.fn()) => {
        render(
            <PullModelPanel
                isOpen
                onClose={onClose}
                onPullStarted={onPullStarted}
            />,
        );
        return { onClose, onPullStarted };
    };

    it('renders a modal drawer in a body portal and autofocuses the model field', async () => {
        renderPanel();

        const dialog = screen.getByRole('dialog', { name: 'Скачать модель' });
        expect(dialog.getAttribute('aria-modal')).toBe('true');
        expect(dialog.parentElement?.getAttribute('data-details-drawer-backdrop')).toBe('true');

        const input = screen.getByLabelText('Название модели (Tag)');
        expect((input as HTMLInputElement).value).toBe('gpt-oss:20b');
        await waitFor(() => expect(document.activeElement).toBe(input));
    });

    it('closes from Escape, the backdrop, and the close button', () => {
        const escape = renderPanel();
        fireEvent.keyDown(document, { key: 'Escape' });
        expect(escape.onClose).toHaveBeenCalledTimes(1);
        cleanup();

        const backdrop = renderPanel();
        fireEvent.click(document.querySelector('[data-details-drawer-backdrop="true"]') as HTMLElement);
        expect(backdrop.onClose).toHaveBeenCalledTimes(1);
        cleanup();

        const closeButton = renderPanel();
        fireEvent.click(screen.getByRole('button', { name: 'Закрыть' }));
        expect(closeButton.onClose).toHaveBeenCalledTimes(1);
    });

    it('starts a trimmed model pull and reports the task', async () => {
        vi.mocked(modelsApi.pullModel).mockResolvedValue({ taskId: 'task-1' });
        const { onClose, onPullStarted } = renderPanel();
        const input = screen.getByLabelText('Название модели (Tag)');
        fireEvent.change(input, { target: { value: '  llama3.1:8b  ' } });
        fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', {
            name: 'Начать загрузку',
        }));

        await waitFor(() => {
            expect(modelsApi.pullModel).toHaveBeenCalledWith('llama3.1:8b');
            expect(onPullStarted).toHaveBeenCalledWith('task-1', 'llama3.1:8b');
            expect(onClose).toHaveBeenCalledTimes(1);
        });
        expect(toast.success).toHaveBeenCalledWith('Загрузка модели запущена');
    });
});
