/**
 * Draggable Block Plugin - перетаскивание блоков и кнопка добавления
 * Использует LexicalDraggableBlockPlugin
 */
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import { DraggableBlockPlugin_EXPERIMENTAL } from '@lexical/react/LexicalDraggableBlockPlugin';
import { $createParagraphNode, $getNodeByKey } from 'lexical';
import { useCallback, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Plus, GripVertical } from 'lucide-react';
import styles from './DraggableBlockPlugin.module.css';

const DRAGGABLE_BLOCK_MENU_CLASSNAME = 'draggable-block-menu';

function isOnMenu(element: HTMLElement): boolean {
  return !!element.closest(`.${DRAGGABLE_BLOCK_MENU_CLASSNAME}`);
}

interface ComponentPickerProps {
  position: { left: number; top: number };
  onClose: () => void;
  onSelect: (type: string) => void;
}

function ComponentPicker({ position, onClose, onSelect }: ComponentPickerProps) {
  const options = [
    { type: 'paragraph', title: 'Параграф', icon: '¶' },
    { type: 'h1', title: 'Заголовок 1', icon: 'H1' },
    { type: 'h2', title: 'Заголовок 2', icon: 'H2' },
    { type: 'h3', title: 'Заголовок 3', icon: 'H3' },
    { type: 'bullet', title: 'Маркированный список', icon: '•' },
    { type: 'number', title: 'Нумерованный список', icon: '1.' },
    { type: 'quote', title: 'Цитата', icon: '"' },
    { type: 'code', title: 'Код', icon: '</>' },
    { type: 'table', title: 'Таблица', icon: '⊞' },
  ];

  return createPortal(
    <div
      className={styles.picker}
      style={{
        left: position.left,
        top: position.top,
      }}
    >
      <div className={styles.pickerHeader}>Добавить блок</div>
      <ul className={styles.pickerList}>
        {options.map((option) => (
          <li key={option.type}>
            <button
              className={styles.pickerItem}
              onClick={() => {
                onSelect(option.type);
                onClose();
              }}
              type="button"
            >
              <span className={styles.pickerIcon}>{option.icon}</span>
              <span className={styles.pickerTitle}>{option.title}</span>
            </button>
          </li>
        ))}
      </ul>
    </div>,
    document.body,
  );
}

export function DraggableBlockPlugin({
  anchorElem = document.body,
}: {
  anchorElem?: HTMLElement;
}): JSX.Element | null {
  const [editor] = useLexicalComposerContext();
  const menuRef = useRef<HTMLDivElement>(null);
  const targetLineRef = useRef<HTMLDivElement>(null);
  const [draggableElement, setDraggableElement] = useState<HTMLElement | null>(null);
  const [pickerPosition, setPickerPosition] = useState<{ left: number; top: number } | null>(null);
  const [targetNodeKey, setTargetNodeKey] = useState<string | null>(null);

  const handleAddClick = useCallback((e: React.MouseEvent) => {
    if (!draggableElement || !menuRef.current) return;

    const rect = menuRef.current.getBoundingClientRect();
    setPickerPosition({
      left: rect.right + 8,
      top: rect.top,
    });

    // Получаем node key
    editor.read(() => {
      const nodeKey = (draggableElement as any).__lexicalKey;
      if (nodeKey) {
        setTargetNodeKey(nodeKey);
      }
    });
  }, [draggableElement, editor]);

  const handleSelect = useCallback((type: string) => {
    if (!targetNodeKey) return;

    editor.update(() => {
      const node = $getNodeByKey(targetNodeKey);
      if (!node) return;

      const paragraph = $createParagraphNode();
      node.insertAfter(paragraph);
      paragraph.selectStart();
    });

    setPickerPosition(null);
    setTargetNodeKey(null);
  }, [editor, targetNodeKey]);

  const handleClosePicker = useCallback(() => {
    setPickerPosition(null);
    setTargetNodeKey(null);
  }, []);

  // Обработчик клика вне пикера
  const handlePickerClickOutside = useCallback((e: MouseEvent) => {
    const target = e.target as HTMLElement;
    if (!target.closest(`.${styles.picker}`) && !target.closest(`.${DRAGGABLE_BLOCK_MENU_CLASSNAME}`)) {
      handleClosePicker();
    }
  }, [handleClosePicker]);

  // Регистрируем обработчик клика вне пикера
  useState(() => {
    document.addEventListener('mousedown', handlePickerClickOutside);
    return () => {
      document.removeEventListener('mousedown', handlePickerClickOutside);
    };
  });

  return (
    <>
      {pickerPosition && (
        <ComponentPicker
          position={pickerPosition}
          onClose={handleClosePicker}
          onSelect={handleSelect}
        />
      )}
      <DraggableBlockPlugin_EXPERIMENTAL
        anchorElem={anchorElem}
        menuRef={menuRef}
        targetLineRef={targetLineRef}
        menuComponent={
          <div ref={menuRef} className={`${styles.menu} ${DRAGGABLE_BLOCK_MENU_CLASSNAME}`}>
            <div className={styles.dragHandle} title="Перетащить блок">
              <GripVertical size={16} />
            </div>
          </div>
        }
        targetLineComponent={
          <div ref={targetLineRef} className={styles.targetLine} />
        }
        isOnMenu={isOnMenu}
        onElementChanged={setDraggableElement}
      />
    </>
  );
}

export default DraggableBlockPlugin;