import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import React from 'react';
import { describe, expect, it, vi } from 'vitest';

import { PushEvaluatorInstructionEditor } from './PushEvaluatorInstructionEditor';
import { PushEvaluatorReferenceAttachment } from './PushEvaluatorReferenceAttachment';

const mocks = vi.hoisted(() => ({
  dictionaries: vi.fn().mockResolvedValue([]),
}));

vi.mock('./pushProfileApi', () => ({
  listPushProjectDictionaries: mocks.dictionaries,
}));

vi.mock('../knowledge/components/editor', () => ({
  KnowledgeEditor: ({
    initialContent,
    onChange,
    toolbarActions,
    toolbarDensity,
    heightMode,
    stickyToolbar,
    visualSupplement,
    additionalNodes,
    additionalMarkdownTransformers,
  }: {
    initialContent: string;
    onChange: (value: string) => void;
    toolbarActions?: React.ReactNode;
    toolbarDensity?: string;
    heightMode?: string;
    stickyToolbar?: boolean;
    visualSupplement?: React.ReactNode;
    additionalNodes?: unknown[];
    additionalMarkdownTransformers?: unknown[];
  }) => (
      <div
        data-knowledge-editor="true"
        data-knowledge-editor-height={heightMode}
        data-knowledge-editor-sticky-toolbar={stickyToolbar || undefined}
        data-additional-node-count={additionalNodes?.length}
        data-additional-transformer-count={additionalMarkdownTransformers?.length}
      >
        <div role="toolbar" data-density={toolbarDensity}>
          {toolbarActions}
        </div>
        <textarea
          aria-label="Инструкция Markdown"
          value={initialContent}
          onChange={event => onChange(event.target.value)}
        />
        {visualSupplement}
      </div>
    ),
}));

describe('PushEvaluatorInstructionEditor', () => {
  it('inserts a reference at the current Markdown caret and restores focus', async () => {
    const onChange = vi.fn();
    render(
      <PushEvaluatorInstructionEditor
        value="Начало  конец"
        onChange={onChange}
      />,
    );

    expect(screen.getByRole('heading', { name: 'Инструкция' })).toBeTruthy();
    const instruction = screen.getByLabelText('Инструкция Markdown') as HTMLTextAreaElement;
    instruction.focus();
    instruction.setSelectionRange(7, 7);

    const referenceTrigger = screen.getByRole('button', {
      name: 'Вставить ссылку на справочник',
    });
    expect(referenceTrigger.textContent).toBe('');
    fireEvent.click(referenceTrigger);
    fireEvent.click(screen.getByRole('menuitem', { name: 'LEGAL_REFERENCE' }));

    expect(onChange).toHaveBeenLastCalledWith(
      'Начало {{reference:LEGAL_REFERENCE}} конец',
    );
    await waitFor(() => {
      const updated = screen.getByLabelText('Инструкция Markdown') as HTMLTextAreaElement;
      expect(document.activeElement).toBe(updated);
      expect(updated.selectionStart).toBe(36);
      expect(updated.selectionEnd).toBe(36);
    });
    expect(screen.queryByText(/Опишите одну проверку/u)).toBeNull();
    expect(screen.getByRole('toolbar').getAttribute('data-density'))
      .toBe('compact');
    expect(document.querySelector('[data-knowledge-editor-height="content"]'))
      .toBeTruthy();
    expect(document.querySelector('[data-knowledge-editor-sticky-toolbar="true"]'))
      .toBeTruthy();
    expect(document.querySelector('[data-additional-node-count="1"]')).toBeTruthy();
    expect(document.querySelector('[data-additional-transformer-count="1"]'))
      .toBeTruthy();
  });

  it('reports an unsupported reference token without silently dropping it', () => {
    render(
      <PushEvaluatorInstructionEditor
        value="Проверить {{reference:UNKNOWN_POLICY}}"
        onChange={vi.fn()}
      />,
    );

    expect(screen.getByText('Неизвестная ссылка на справочник')).toBeTruthy();
    expect(screen.getByText(/Исправьте маркеры: UNKNOWN_POLICY\./u)).toBeTruthy();
  });

  it('links an unavailable dictionary resource in a new tab', () => {
    render(
      <PushEvaluatorReferenceAttachment
        projectId="project-42"
        referenceType="EDITORIAL_LEXICON"
      />,
    );

    const attachment = screen.getByRole('region', {
      name: 'Справочник «EDITORIAL_LEXICON», только чтение',
    });
    expect(attachment.getAttribute('contenteditable')).toBe('false');
    expect(within(attachment).getByText(
      'Опубликованная версия справочника недоступна.',
    )).toBeTruthy();
    expect(within(attachment).getByRole('group', {
      name: 'Действия справочника «EDITORIAL_LEXICON»',
    }).textContent).toContain(
      'Элемент редактора · EDITORIAL_LEXICON · версия не загружена',
    );
    const link = within(attachment).getByRole('link', {
      name: 'Открыть справочник в новой вкладке',
    });
    expect(link.getAttribute('href')).toContain(
      'projectId=project-42&dictionary=EDITORIAL_LEXICON',
    );
    expect(link.getAttribute('target')).toBe('_blank');
    expect(link.getAttribute('rel')).toBe('noopener noreferrer');
  });

  it('renders one published dictionary row in the attachment', () => {
    render(
      <PushEvaluatorReferenceAttachment
        projectId="project-42"
        referenceType="EDITORIAL_LEXICON"
        preview={{
        type: 'EDITORIAL_LEXICON',
        displayName: 'Редакторский словарь команды',
        description: 'Текст, который настроен на странице справочника.',
        version: 4,
        status: 'PUBLISHED',
        entries: Array.from({ length: 7 }, (_, index) => ({
          entryId: `entry-${index + 1}`,
          term: `Термин ${index + 1}`,
          value: index === 0 ? 'Допустимая формулировка' : null,
          note: index === 0 ? 'Использовать без изменений' : null,
        })),
        }}
      />,
    );

    expect(screen.getByRole('heading', {
      name: 'Редакторский словарь команды',
    })).toBeTruthy();
    const attachment = screen.getByRole('region', {
      name: 'Справочник «Редакторский словарь команды», только чтение',
    });
    const actions = within(attachment).getByRole('group', {
      name: 'Действия справочника «Редакторский словарь команды»',
    });
    expect(actions.textContent).toContain(
      'Элемент редактора · Редакторский словарь команды · текущая v4 · 7 записей',
    );
    expect(within(attachment).getByText(
      'Текст, который настроен на странице справочника.',
    )).toBeTruthy();
    const table = within(attachment).getByRole('table');
    expect(within(table).getByRole('columnheader', { name: 'Значение' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Замена' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Комментарий' })).toBeTruthy();
    expect(within(table).getByText('Термин 1')).toBeTruthy();
    expect(within(table).queryByText('Термин 2')).toBeNull();
    expect(within(table).getByText(
      'Показано 1 из 7 подходящих записей; таблица неполная',
    )).toBeTruthy();
  });

  it('keeps empty dictionary columns and uses a human entry count', () => {
    render(
      <PushEvaluatorReferenceAttachment
        projectId="project-42"
        referenceType="EXCEPTIONS"
        preview={{
        type: 'EXCEPTIONS',
        displayName: 'Исключения доставки',
        description: 'Исключения, настроенные владельцем проекта.',
        version: 8,
        status: 'PUBLISHED',
        entries: Array.from({ length: 4 }, (_, index) => ({
          entryId: `exception-${index + 1}`,
          term: `Исключение ${index + 1}`,
          value: null,
          note: `Пояснение ${index + 1}`,
        })),
        }}
      />,
    );

    expect(screen.getByRole('heading', { name: 'Исключения доставки' }))
      .toBeTruthy();
    const attachment = screen.getByRole('region', {
      name: 'Справочник «Исключения доставки», только чтение',
    });
    const actions = within(attachment).getByRole('group', {
      name: 'Действия справочника «Исключения доставки»',
    });
    expect(actions.textContent).toContain(
      'Элемент редактора · Исключения доставки · текущая v8 · 4 записи',
    );
    const table = within(attachment).getByRole('table');
    expect(within(table).queryByRole('columnheader', { name: 'Замена' })).toBeNull();
    expect(within(table).getByText('Исключение 1')).toBeTruthy();
    expect(within(table).getByText('Пояснение 1')).toBeTruthy();
  });
});
