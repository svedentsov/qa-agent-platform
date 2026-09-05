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
    tableClassName,
    enableTableCellResizing,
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
    tableClassName?: string;
    enableTableCellResizing?: boolean;
    visualSupplement?: React.ReactNode;
    additionalNodes?: unknown[];
    additionalMarkdownTransformers?: unknown[];
  }) => (
      <div
        data-knowledge-editor="true"
        data-knowledge-editor-height={heightMode}
        data-knowledge-editor-sticky-toolbar={stickyToolbar || undefined}
        data-knowledge-editor-table-class={tableClassName}
        data-knowledge-editor-table-resizing={String(enableTableCellResizing)}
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
  it('does not remount the editor when delayed parent updates echo local typing', async () => {
    const onChange = vi.fn();
    const { rerender } = render(
      <PushEvaluatorInstructionEditor
        value="Начало"
        onChange={onChange}
      />,
    );
    const initialEditor = screen.getByLabelText('Инструкция Markdown');

    fireEvent.change(initialEditor, { target: { value: 'Начало A' } });
    fireEvent.change(initialEditor, { target: { value: 'Начало AB' } });
    expect(onChange).toHaveBeenNthCalledWith(1, 'Начало A');
    expect(onChange).toHaveBeenNthCalledWith(2, 'Начало AB');

    rerender(
      <PushEvaluatorInstructionEditor
        value="Начало A"
        onChange={onChange}
      />,
    );
    await waitFor(() => {
      expect(screen.getByLabelText('Инструкция Markdown')).toBe(initialEditor);
      expect((initialEditor as HTMLTextAreaElement).value).toBe('Начало AB');
    });

    rerender(
      <PushEvaluatorInstructionEditor
        value="Начало AB"
        onChange={onChange}
      />,
    );
    await waitFor(() => {
      expect(screen.getByLabelText('Инструкция Markdown')).toBe(initialEditor);
    });
  });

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
    expect(document.querySelector(
      '[data-knowledge-editor-table-class="data-table-document"]',
    )).toBeTruthy();
    expect(document.querySelector(
      '[data-knowledge-editor-table-resizing="false"]',
    )).toBeTruthy();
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
    expect(table.parentElement?.classList.contains('data-table-frame')).toBe(false);
    expect(table.parentElement?.classList.contains('data-table-frame-contained'))
      .toBe(false);
    expect(within(table).getByRole('columnheader', { name: 'Значение' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Замена' })).toBeTruthy();
    expect(within(table).getByRole('columnheader', { name: 'Комментарий' })).toBeTruthy();
    expect(within(table).getByText('Термин 1')).toBeTruthy();
    expect(within(table).queryByText('Термин 2')).toBeNull();
    expect(within(table).getByRole('button', {
      name: 'Показать все 7 записей справочника «Редакторский словарь команды»',
    }).textContent).toBe(
      'Показано 1 из 7 подходящих записей; таблица неполная',
    );
  });

  it('expands only the selected dictionary attachment', async () => {
    render(
      <>
        <PushEvaluatorReferenceAttachment
          referenceType="EDITORIAL_LEXICON"
          preview={{
            type: 'EDITORIAL_LEXICON',
            displayName: 'Редакционный словарь',
            description: 'Редакционные замены.',
            version: 5,
            status: 'PUBLISHED',
            entries: Array.from({ length: 3 }, (_, index) => ({
              entryId: `lexicon-${index + 1}`,
              term: `Термин ${index + 1}`,
              value: `Замена ${index + 1}`,
              note: `Пояснение ${index + 1}`,
            })),
          }}
        />
        <PushEvaluatorReferenceAttachment
          referenceType="EXCEPTIONS"
          preview={{
            type: 'EXCEPTIONS',
            displayName: 'Исключения',
            description: 'Условия исключения.',
            version: 2,
            status: 'PUBLISHED',
            entries: Array.from({ length: 2 }, (_, index) => ({
              entryId: `exception-${index + 1}`,
              term: `Исключение ${index + 1}`,
              value: null,
              note: `Условие ${index + 1}`,
            })),
          }}
        />
      </>,
    );

    const lexicon = screen.getByRole('region', {
      name: 'Справочник «Редакционный словарь», только чтение',
    });
    const exceptions = screen.getByRole('region', {
      name: 'Справочник «Исключения», только чтение',
    });

    fireEvent.click(within(lexicon).getByRole('button', {
      name: 'Показать все 3 записи справочника «Редакционный словарь»',
    }));

    await waitFor(() => {
      expect(within(lexicon).getByText('Термин 3')).toBeTruthy();
    });
    expect(within(lexicon).getByRole('button', {
      name: 'Свернуть справочник «Редакционный словарь» до одной записи',
    }).textContent).toBe('Показаны все 3 записи; свернуть');
    expect(within(exceptions).queryByText('Исключение 2')).toBeNull();
    expect(within(exceptions).getByRole('button', {
      name: 'Показать все 2 записи справочника «Исключения»',
    })).toBeTruthy();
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
