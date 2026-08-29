import { fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import { KEY_ESCAPE_COMMAND } from 'lexical';
import { describe, expect, it, vi } from 'vitest';

const mocks = vi.hoisted(() => ({
  dispatchCommand: vi.fn(),
  pluginProps: null as null | {
    onClose?: () => void;
    onOpen?: () => void;
  },
}));

vi.mock('@lexical/react/LexicalComposerContext', () => ({
  useLexicalComposerContext: () => [{
    dispatchCommand: mocks.dispatchCommand,
    update: (callback: () => void) => callback(),
  }],
}));

vi.mock('@lexical/react/LexicalTypeaheadMenuPlugin', () => ({
  MenuOption: class MenuOption {
    key: string;
    ref = { current: null };

    constructor(key: string) {
      this.key = key;
    }

    setRefElement = () => undefined;
  },
  useBasicTypeaheadTriggerMatch: () => () => null,
  LexicalTypeaheadMenuPlugin: (props: typeof mocks.pluginProps) => {
    mocks.pluginProps = props;
    return (
      <button type="button" onClick={() => props?.onOpen?.()}>
        Открыть меню команд
      </button>
    );
  },
}));

import ComponentPickerPlugin from './ComponentPickerPlugin';

describe('ComponentPickerPlugin scroll lifecycle', () => {
  it('closes the slash-command popover after the surrounding surface scrolls', () => {
    render(<ComponentPickerPlugin />);
    fireEvent.click(screen.getByRole('button', { name: 'Открыть меню команд' }));
    fireEvent.scroll(document);

    expect(mocks.dispatchCommand).toHaveBeenCalledWith(
      KEY_ESCAPE_COMMAND,
      expect.objectContaining({ key: 'Escape' }),
    );
  });
});
