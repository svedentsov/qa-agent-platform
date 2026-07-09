import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { api } from '@/api';
import { IntegrationConfigPanel } from './IntegrationConfigPanel';

vi.mock('@/api', () => ({
  api: {
    saveIntegration: vi.fn(),
    getIntegrationById: vi.fn(),
    checkIntegrationConnection: vi.fn(),
    deleteIntegration: vi.fn(),
  },
}));

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

describe('IntegrationConfigPanel', () => {
  it('показывает ошибки и не сохраняет пустую интеграцию', () => {
    const onClose = vi.fn();
    const onSuccess = vi.fn();

    render(
      <IntegrationConfigPanel
        isOpen
        initialType="JIRA"
        onClose={onClose}
        onSuccess={onSuccess}
      />
    );

    fireEvent.change(screen.getByLabelText('Название'), { target: { value: '' } });
    fireEvent.click(screen.getByRole('button', { name: 'Подключить' }));

    expect(screen.getByText('Укажите название интеграции.')).toBeTruthy();
    expect(screen.getByText('Укажите базовый URL.')).toBeTruthy();
    expect(screen.getByText('Укажите id / email.')).toBeTruthy();
    expect(screen.getByText('Укажите api-ключ.')).toBeTruthy();
    expect(api.saveIntegration).not.toHaveBeenCalled();
    expect(onSuccess).not.toHaveBeenCalled();
    expect(onClose).not.toHaveBeenCalled();
  });
});
