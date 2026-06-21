import { cleanup, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MermaidDiagram } from './MermaidDiagram';

const mocks = vi.hoisted(() => ({
  initialize: vi.fn(),
  parse: vi.fn(),
  render: vi.fn(),
}));

vi.mock('mermaid', () => ({
  default: mocks,
}));

vi.mock('react-hot-toast', () => ({
  default: {
    error: vi.fn(),
    success: vi.fn(),
  },
}));

describe('MermaidDiagram', () => {
  beforeEach(() => {
    mocks.initialize.mockClear();
    mocks.parse.mockReset();
    mocks.render.mockReset();
    mocks.parse.mockResolvedValue({ diagramType: 'flowchart-v2' });
    mocks.render.mockResolvedValue({
      svg: '<svg><text>Rendered diagram</text></svg>',
    });
  });

  afterEach(() => {
    cleanup();
  });

  it('renders a valid Mermaid SVG', async () => {
    render(<MermaidDiagram chart={'graph TD\nA-->B'} />);

    await waitFor(() => {
      expect(screen.getByText('Rendered diagram')).toBeTruthy();
    });
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('shows a friendly error when Mermaid parsing fails', async () => {
    mocks.parse.mockRejectedValue(new Error('Parse error on line 1'));

    render(<MermaidDiagram chart="not a diagram" />);

    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('Не удалось отрисовать Mermaid-диаграмму');
    expect(screen.queryByText('Parse error on line 1')).toBeNull();
    expect(mocks.render).not.toHaveBeenCalled();
  });

  it('does not render Mermaid error SVGs as diagrams', async () => {
    mocks.render.mockResolvedValue({
      svg: '<svg><g><text class="error-text">Syntax error in text</text><text class="error-text">mermaid version 11.15.0</text></g></svg>',
    });

    const { container } = render(<MermaidDiagram chart="error" />);

    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('Не удалось отрисовать Mermaid-диаграмму');
    expect(screen.queryByText('Syntax error in text')).toBeNull();
    expect(screen.queryByText('mermaid version 11.15.0')).toBeNull();
    expect(container.querySelector('.error-text')).toBeNull();
  });
});
