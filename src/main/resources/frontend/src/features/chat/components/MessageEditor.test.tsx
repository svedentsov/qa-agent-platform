import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { CHAT_QUERY_LIMIT } from '../hooks/chatInputTypes';
import { MessageEditor } from './MessageEditor';

describe('MessageEditor', () => {
  afterEach(() => {
    cleanup();
  });

  it('saves an edited message at the shared 65,536 UTF-16 code-unit limit', () => {
    const onSave = vi.fn();
    const accepted = '😀'.repeat(CHAT_QUERY_LIMIT / 2);
    render(<MessageEditor initialText="before" onSave={onSave} onCancel={vi.fn()} />);

    const editor = screen.getByRole('textbox', {name: 'Редактирование сообщения'});
    fireEvent.change(editor, {target: {value: accepted}});
    fireEvent.click(screen.getByRole('button', {name: 'Сохранить'}));

    expect(accepted).toHaveLength(CHAT_QUERY_LIMIT);
    expect(onSave).toHaveBeenCalledWith(accepted);
  });

  it('blocks button and Enter submission beyond the shared limit', () => {
    const onSave = vi.fn();
    const rejected = 'я'.repeat(CHAT_QUERY_LIMIT + 1);
    render(<MessageEditor initialText="before" onSave={onSave} onCancel={vi.fn()} />);

    const editor = screen.getByRole('textbox', {name: 'Редактирование сообщения'});
    fireEvent.change(editor, {target: {value: rejected}});
    const saveButton = screen.getByRole('button', {name: 'Сохранить'}) as HTMLButtonElement;

    expect(editor.getAttribute('aria-invalid')).toBe('true');
    expect(screen.getByRole('status').textContent).toContain('65');
    expect(saveButton.disabled).toBe(true);
    fireEvent.click(saveButton);
    fireEvent.keyDown(editor, {key: 'Enter'});
    expect(onSave).not.toHaveBeenCalled();
  });

  it('keeps Escape cancellation available for an oversized edit', () => {
    const onCancel = vi.fn();
    render(<MessageEditor initialText="before" onSave={vi.fn()} onCancel={onCancel} />);

    const editor = screen.getByRole('textbox', {name: 'Редактирование сообщения'});
    fireEvent.change(editor, {target: {value: 'я'.repeat(CHAT_QUERY_LIMIT + 1)}});
    fireEvent.keyDown(editor, {key: 'Escape'});

    expect(onCancel).toHaveBeenCalledTimes(1);
  });
});
