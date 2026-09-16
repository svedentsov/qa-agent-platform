import React from 'react';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PushLlmExchangeViewer } from './PushLlmExchangeViewer';
const props = () => ({ exchangeKey: 'attempt-one', request: { value: '[system]\nExact instruction\n[user]\n{"title":"Push"}', available: true, unavailableMessage: 'Запрос недоступен' },
  response: { value: '{"score":0,"reason":"Exact reply"}', available: true, unavailableMessage: 'Ответ недоступен' } });
beforeEach(() => window.localStorage.clear()); afterEach(() => { cleanup(); vi.restoreAllMocks(); });
describe('shared payload viewer characterization', () => {
  it('keeps Markdown/Pretty, exact Raw and independent wrap preferences without saving any text', () => {
    const p = props(); render(<PushLlmExchangeViewer {...p} />);
    const request = screen.getByRole('region', { name: 'Запрос к языковой модели' }), response = screen.getByRole('region', { name: 'Ответ языковой модели' });
    expect(request.textContent).toContain('Exact instruction'); expect(response.textContent).toContain('"score": 0');
    fireEvent.click(within(request.closest('section')!).getByRole('button', { name: 'Текущий вид: С форматированием (Markdown). Переключить на исходный текст', exact: true })); expect(request.parentElement).toBeNull();
    expect(screen.getByRole('region', { name: 'Запрос к языковой модели' }).textContent).toBe(p.request.value);
    fireEvent.click(screen.getByRole('button', { name: 'Включить перенос строк: Запрос к языковой модели' }));
    expect(screen.getByRole('region', { name: 'Запрос к языковой модели' }).getAttribute('data-wrap-lines')).toBe('true');
    expect(response.hasAttribute('data-wrap-lines')).toBe(false);
    const saved = window.localStorage.getItem('push-quality-row-llm-payload-preferences-v1')!;
    expect(saved).toContain('"viewMode":"raw"'); expect(saved).not.toMatch(/Exact|Push|score/);
  });
  it('preserves keyboard split bounds, double-click reset and persisted ratio', () => {
    render(<PushLlmExchangeViewer {...props()} />); const separator = screen.getByRole('separator', { name: 'Изменить соотношение ширины запроса и ответа модели' });
    fireEvent.keyDown(separator, { key: 'ArrowRight' }); expect(separator.getAttribute('aria-valuenow')).toBe('55');
    fireEvent.keyDown(separator, { key: 'Home' }); expect(separator.getAttribute('aria-valuenow')).toBe('25');
    fireEvent.keyDown(separator, { key: 'ArrowLeft' }); expect(separator.getAttribute('aria-valuenow')).toBe('25');
    fireEvent.keyDown(separator, { key: 'End' }); expect(separator.getAttribute('aria-valuenow')).toBe('75');
    fireEvent.doubleClick(separator); expect(separator.getAttribute('aria-valuenow')).toBe('50'); expect(window.localStorage.getItem('push-quality-row-llm-payload-split-v1')).toBe('50');
  });
  it('still opens the existing prompt instruction dialog from the request title', () => {
    const onTitleClick = vi.fn(); const p = props(); render(<PushLlmExchangeViewer {...p} request={{ ...p.request, onTitleClick, titleExpanded: false }} />);
    fireEvent.click(screen.getByRole('button', { name: 'Запрос к языковой модели: открыть инструкцию проверки' })); expect(onTitleClick).toHaveBeenCalledTimes(1);
  });
  it('does not load remote Markdown images or render active HTML/links', () => {
    const p = props(); p.request.value = '## Примеры\n\n| Тип | Вход | Ожидаемый score | Обоснование | Evidence |\n|---|---|---|---|---|\n| Test | ![remote](https://example.invalid/pixel) | 1 | [link](https://example.invalid) | <img src="https://example.invalid/raw"> |';
    const { container } = render(<PushLlmExchangeViewer {...p} />); expect(container.querySelector('img,a,iframe,script')).toBeNull();
  });
  it('keeps the entire large raw text without thousands of line nodes or Markdown AST work', () => {
    const p = props(); p.request.value = 'line\n'.repeat(20000); render(<PushLlmExchangeViewer {...p} />);
    const region = screen.getByRole('region', { name: 'Запрос к языковой модели' }); expect(region.textContent).toBe(p.request.value);
    expect(region.querySelectorAll('[data-payload-line]')).toHaveLength(0); expect(region.getAttribute('aria-description')).toContain('исходном виде');
  });
  it('survives denied local storage and corrupt preferences', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => { throw new Error('denied'); });
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('denied'); });
    render(<PushLlmExchangeViewer {...props()} />); expect(screen.getByRole('region', { name: 'Запрос к языковой модели' }).textContent).toContain('Exact instruction');
    fireEvent.click(screen.getByRole('button', { name: 'Включить перенос строк: Ответ языковой модели' })); expect(screen.getByRole('region', { name: 'Ответ языковой модели' }).getAttribute('data-wrap-lines')).toBe('true');
  });
  it('does not show formatting controls for unavailable content', () => {
    const p = props(); render(<PushLlmExchangeViewer {...p} response={{ ...p.response, available: false, value: null }} />);
    expect(screen.getByText('Ответ недоступен')).toBeTruthy(); expect(screen.queryByRole('region', { name: 'Ответ языковой модели' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Включить перенос строк: Ответ языковой модели' })).toBeNull();
  });
});
