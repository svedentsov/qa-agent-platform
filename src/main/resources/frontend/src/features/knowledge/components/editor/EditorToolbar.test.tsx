import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import React from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';

const mocks = vi.hoisted(() => {
  const preservedSelection = {
    formatText: vi.fn(),
    getNodes: vi.fn(() => []),
    hasFormat: vi.fn(() => false),
  };
  const selection = {
    clone: vi.fn(() => preservedSelection),
    formatText: vi.fn(),
    getNodes: vi.fn(() => []),
    hasFormat: vi.fn(() => false),
  };
  const displacedSelection = {
    clone: vi.fn(),
    formatText: vi.fn(),
    getNodes: vi.fn(() => []),
    hasFormat: vi.fn(() => false),
  };
  let currentSelection = selection;
  const editor = {
    dispatchCommand: vi.fn(),
    getEditorState: vi.fn(() => ({ read: (callback: () => void) => callback() })),
    registerCommand: vi.fn(() => () => undefined),
    registerUpdateListener: vi.fn(() => () => undefined),
    update: vi.fn((callback: () => void) => callback()),
  };

  return {
    createHeadingNode: vi.fn(() => ({ type: 'heading' })),
    displacedSelection,
    editor,
    getCurrentSelection: () => currentSelection,
    preservedSelection,
    resetSelection: () => {
      currentSelection = selection;
    },
    selection,
    setCurrentSelection: (nextSelection: typeof currentSelection) => {
      currentSelection = nextSelection;
    },
    setSelection: vi.fn((nextSelection) => {
      currentSelection = nextSelection;
    }),
    setBlocksType: vi.fn((_selection, createNode: () => unknown) => createNode()),
  };
});

vi.mock('@lexical/react/LexicalComposerContext', () => ({
  useLexicalComposerContext: () => [mocks.editor],
}));

vi.mock('lexical', async importOriginal => {
  const actual = await importOriginal<typeof import('lexical')>();
  return {
    ...actual,
    $getSelection: () => mocks.getCurrentSelection(),
    $isRangeSelection: () => true,
    $setSelection: mocks.setSelection,
  };
});

vi.mock('@lexical/rich-text', async importOriginal => {
  const actual = await importOriginal<typeof import('@lexical/rich-text')>();
  return {
    ...actual,
    $createHeadingNode: mocks.createHeadingNode,
    $isHeadingNode: () => false,
    $isQuoteNode: () => false,
  };
});

vi.mock('@lexical/selection', () => ({
  $setBlocksType: mocks.setBlocksType,
}));

vi.mock('@lexical/list', async importOriginal => {
  const actual = await importOriginal<typeof import('@lexical/list')>();
  return { ...actual, $isListNode: () => false };
});

vi.mock('@lexical/code', async importOriginal => {
  const actual = await importOriginal<typeof import('@lexical/code')>();
  return { ...actual, $isCodeNode: () => false };
});

import EditorToolbar from './EditorToolbar';

describe('EditorToolbar block style menu', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocks.resetSelection();
  });

  it('renders outside the clipped toolbar, restores the caret and closes on scroll', async () => {
    render(<EditorToolbar density="compact" sticky />);

    const toolbar = screen.getByRole('toolbar', { name: 'Панель форматирования' });
    expect(toolbar.getAttribute('data-sticky')).toBe('true');
    expect(screen.queryByRole('button', { name: 'По левому краю' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'По центру' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'По правому краю' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'По ширине' })).toBeNull();

    const trigger = screen.getByRole('button', { name: 'Выбрать тип блока' });
    fireEvent.mouseDown(trigger);
    fireEvent.click(trigger);
    expect(mocks.selection.clone).toHaveBeenCalledTimes(1);

    const menu = screen.getByRole('menu', { name: 'Типы блоков' });
    expect(menu.parentElement).toBe(document.body);

    const headingOption = screen.getByRole('menuitem', { name: /Заголовок 1/u });
    const mouseDown = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
    headingOption.dispatchEvent(mouseDown);
    expect(mouseDown.defaultPrevented).toBe(true);

    mocks.setCurrentSelection(mocks.displacedSelection);
    fireEvent.click(headingOption);
    expect(mocks.setSelection).toHaveBeenCalledWith(mocks.preservedSelection);
    expect(mocks.setBlocksType).toHaveBeenCalledWith(
      mocks.preservedSelection,
      expect.any(Function),
    );
    expect(mocks.setBlocksType).toHaveBeenCalled();
    expect(mocks.createHeadingNode).toHaveBeenCalledWith('h1');

    fireEvent.click(trigger);
    expect(screen.getByRole('menu', { name: 'Типы блоков' })).toBeTruthy();
    fireEvent.scroll(document);

    await waitFor(() => {
      expect(screen.queryByRole('menu', { name: 'Типы блоков' })).toBeNull();
    });
  });
});
