import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { MetricLibraryTemplateResponse } from '../../types';
import { MetricLibraryWorkspace } from './MetricLibraryWorkspace';

const templates: MetricLibraryTemplateResponse[] = [
  {
    id: 'template-1',
    code: 'enterprise_default',
    name: 'Enterprise Default',
    description: 'Balanced model',
    status: 'active',
    version: '1.0.0',
    recommended: true,
    supportedAgentTypes: ['chat', 'rag'],
    templateConfig: {
      groupWeights: {
        quality: 50,
        safety: 20,
      },
    },
    createdAt: '2026-04-24T10:00:00.000Z',
    updatedAt: '2026-04-24T10:00:00.000Z',
  },
  {
    id: 'template-2',
    code: 'cost_sensitive',
    name: 'Cost Sensitive',
    description: 'Cost focused model',
    status: 'active',
    version: '1.0.0',
    recommended: false,
    supportedAgentTypes: ['function_calling'],
    templateConfig: {},
    createdAt: '2026-04-24T10:00:00.000Z',
    updatedAt: '2026-04-24T10:00:00.000Z',
  },
];

describe('MetricLibraryWorkspace', () => {
  afterEach(cleanup);

  it('renders templates and group weights from template config', () => {
    render(
      <MetricLibraryWorkspace
        templates={templates}
        selectedTemplate={templates[0]}
        onSelectTemplate={vi.fn()}
        onApplyTemplate={vi.fn()}
      />
    );

    expect(screen.getAllByText('Enterprise Default')[0]).toBeTruthy();
    expect(screen.getByText('Качество ответов')).toBeTruthy();
    expect(screen.getByText('Безопасность')).toBeTruthy();
    expect(screen.getByText('50%')).toBeTruthy();
  });

  it('selects and applies a template', async () => {
    const user = userEvent.setup();
    const onSelectTemplate = vi.fn();
    const onApplyTemplate = vi.fn();

    render(
      <MetricLibraryWorkspace
        templates={templates}
        selectedTemplate={templates[1]}
        onSelectTemplate={onSelectTemplate}
        onApplyTemplate={onApplyTemplate}
      />
    );

    await user.click(screen.getByRole('button', { name: /Enterprise Default/ }));
    expect(onSelectTemplate).toHaveBeenCalledWith(templates[0]);

    await user.click(screen.getByRole('button', { name: /Применить/ }));
    expect(onApplyTemplate).toHaveBeenCalledWith(templates[1]);
  });
});
