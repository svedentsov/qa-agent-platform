import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import { $createTableNodeWithDimensions, INSERT_TABLE_COMMAND } from '@lexical/table';
import { $getSelection, $isRangeSelection, COMMAND_PRIORITY_EDITOR } from 'lexical';
import { useEffect } from 'react';

export function TablePlugin(): null {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    if (!editor.hasNodes([$createTableNodeWithDimensions])) {
      console.error('TablePlugin: TableNode not registered on editor');
      return;
    }

    return editor.registerCommand(
      INSERT_TABLE_COMMAND,
      ({ columns, rows, includeHeaders }) => {
        const selection = $getSelection();
        if (!$isRangeSelection(selection)) {
          return true;
        }

        const tableNode = $createTableNodeWithDimensions(
          rows,
          columns,
          includeHeaders,
        );
        selection.insertNodes([tableNode]);

        return true;
      },
      COMMAND_PRIORITY_EDITOR,
    );
  }, [editor]);

  return null;
}

export default TablePlugin;