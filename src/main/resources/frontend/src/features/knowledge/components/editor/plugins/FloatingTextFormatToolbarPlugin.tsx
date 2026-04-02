import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import { useCallback, useEffect, useRef, useState } from 'react';
import {
  $getSelection,
  $isRangeSelection,
  FORMAT_TEXT_COMMAND,
  TextFormatType,
  $getSelectionStyleValueForProperty,
} from 'lexical';
import { mergeRegister } from '@lexical/utils';
import { createPortal } from 'react-dom';
import {
  INSERT_UNORDERED_LIST_COMMAND,
  INSERT_ORDERED_LIST_COMMAND,
} from '@lexical/list';
import { TOGGLE_LINK_COMMAND, $isLinkNode, LinkNode } from '@lexical/link';
import { $isCodeNode, $isCodeHighlightNode } from '@lexical/code';
import styles from './FloatingTextFormatToolbar.module.css';

// Импортируем константы
import {
  TEXT_FORMAT_COMMANDS,
  LIST_COMMANDS,
  SPECIAL_BLOCK_COMMANDS,
  LINK_CONTEXT_COMMANDS,
  COMMENT_COMMANDS,
  type FormatCommand,
} from '../constants';

// Типы контекста выделения
type SelectionContext = 'text' | 'link' | 'code' | 'none';

interface SelectionInfo {
  context: SelectionContext;
  linkUrl?: string;
  hasFormat: {
    bold: boolean;
    italic: boolean;
    underline: boolean;
    strikethrough: boolean;
    code: boolean;
  };
}

function getSelectionRect(): DOMRect | null {
  const selection = window.getSelection();
  if (!selection || selection.rangeCount === 0) return null;
  
  const range = selection.getRangeAt(0);
  return range.getBoundingClientRect();
}

interface ToolbarButtonProps {
  command: FormatCommand;
  isActive?: boolean;
  isDisabled?: boolean;
  onClick: () => void;
}

function ToolbarButton({ command, isActive, isDisabled, onClick }: ToolbarButtonProps) {
  const Icon = command.icon;
  return (
    <button
      className={`${styles.button} ${isActive ? styles.active : ''} ${isDisabled ? styles.disabled : ''}`}
      title={`${command.label}${command.shortcut ? ` (${command.shortcut})` : ''}`}
      onClick={onClick}
      type="button"
      disabled={isDisabled}
    >
      <Icon size={16} />
    </button>
  );
}

function Separator() {
  return <div className={styles.separator} />;
}

function ButtonGroup({ children, label }: { children: React.ReactNode; label: string }) {
  return (
    <div className={styles.buttonGroup} role="group" aria-label={label}>
      {children}
    </div>
  );
}

/**
 * Определяет контекст выделения
 */
function getSelectionInfo(editor: ReturnType<typeof useLexicalComposerContext>[0]): SelectionInfo {
  let info: SelectionInfo = {
    context: 'none',
    hasFormat: {
      bold: false,
      italic: false,
      underline: false,
      strikethrough: false,
      code: false,
    },
  };

  editor.getEditorState().read(() => {
    const selection = $getSelection();
    
    if (!$isRangeSelection(selection)) {
      return;
    }

    // Проверяем форматы
    info.hasFormat = {
      bold: selection.hasFormat('bold'),
      italic: selection.hasFormat('italic'),
      underline: selection.hasFormat('underline'),
      strikethrough: selection.hasFormat('strikethrough'),
      code: selection.hasFormat('code'),
    };

    // Проверяем, есть ли ссылка в выделении
    const nodes = selection.getNodes();
    
    for (const node of nodes) {
      // Проверяем LinkNode
      if ($isLinkNode(node)) {
        info.context = 'link';
        info.linkUrl = node.getURL();
        return;
      }
      
      // Проверяем родительский LinkNode
      const parent = node.getParent();
      if (parent && $isLinkNode(parent)) {
        info.context = 'link';
        info.linkUrl = parent.getURL();
        return;
      }
      
      // Проверяем CodeNode или CodeHighlightNode
      if ($isCodeNode(node) || $isCodeHighlightNode(node)) {
        info.context = 'code';
        return;
      }
      
      // Проверяем родительский CodeNode
      const codeParent = node.getParent();
      if (codeParent && ($isCodeNode(codeParent) || $isCodeHighlightNode(codeParent))) {
        info.context = 'code';
        return;
      }
    }

    // Если нет специального контекста — обычный текст
    if (!selection.isCollapsed()) {
      info.context = 'text';
    }
  });

  return info;
}

/**
 * Модальное окно для редактирования ссылки
 */
function LinkEditorModal({
  initialUrl,
  onSubmit,
  onCancel,
}: {
  initialUrl?: string;
  onSubmit: (url: string) => void;
  onCancel: () => void;
}) {
  const [url, setUrl] = useState(initialUrl || 'https://');
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    inputRef.current?.focus();
    inputRef.current?.select();
  }, []);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (url.trim()) {
      onSubmit(url.trim());
    }
  };

  const handleKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === 'Escape') {
      onCancel();
    }
  };

  return (
    <div className={styles.modalOverlay} onClick={onCancel}>
      <form 
        className={styles.modal} 
        onClick={(e) => e.stopPropagation()}
        onSubmit={handleSubmit}
        onKeyDown={handleKeyDown}
      >
        <label className={styles.modalLabel}>URL ссылки</label>
        <input
          ref={inputRef}
          type="url"
          value={url}
          onChange={(e) => setUrl(e.target.value)}
          className={styles.modalInput}
          placeholder="https://example.com"
        />
        <div className={styles.modalActions}>
          <button type="button" onClick={onCancel} className={styles.modalButtonCancel}>
            Отмена
          </button>
          <button type="submit" className={styles.modalButtonSubmit}>
            {initialUrl ? 'Сохранить' : 'Добавить'}
          </button>
        </div>
      </form>
    </div>
  );
}

export function FloatingTextFormatToolbarPlugin(): JSX.Element | null {
  const [editor] = useLexicalComposerContext();
  const [isVisible, setIsVisible] = useState(false);
  const [isHidden, setIsHidden] = useState(false);
  const [position, setPosition] = useState({ x: 0, y: 0 });
  const [selectionInfo, setSelectionInfo] = useState<SelectionInfo>({
    context: 'none',
    hasFormat: { bold: false, italic: false, underline: false, strikethrough: false, code: false },
  });
  const [showLinkModal, setShowLinkModal] = useState(false);
  const [editingLinkUrl, setEditingLinkUrl] = useState<string | undefined>();
  const toolbarRef = useRef<HTMLDivElement>(null);
  const contentEditableRef = useRef<HTMLElement | null>(null);

  // Находим contentEditable элемент при монтировании
  useEffect(() => {
    const rootElement = editor.getRootElement();
    contentEditableRef.current = rootElement;
  }, [editor]);

  // Обновление позиции и видимости тулбара
  const updateToolbar = useCallback(() => {
    const info = getSelectionInfo(editor);
    setSelectionInfo(info);

    if (info.context === 'none') {
      setIsVisible(false);
      setIsHidden(false);
      return;
    }

    const rect = getSelectionRect();
    if (!rect) {
      setIsVisible(false);
      setIsHidden(false);
      return;
    }

    // Получаем contentEditable контейнер
    const contentEditable = contentEditableRef.current;
    if (!contentEditable) {
      setIsVisible(false);
      setIsHidden(false);
      return;
    }

    const containerRect = contentEditable.getBoundingClientRect();
    const toolbarHeight = 44;
    const hideThreshold = toolbarHeight + 8; // Порог для начала скрытия

    // Вычисляем насколько toolbar выходит за границы
    let hiddenAmount = 0;
    
    // Проверяем верхнюю границу
    if (rect.top < containerRect.top + hideThreshold) {
      const overflow = containerRect.top + hideThreshold - rect.top;
      hiddenAmount = Math.min(overflow, toolbarHeight);
    }
    
    // Проверяем нижнюю границу
    if (rect.bottom > containerRect.bottom - hideThreshold) {
      const overflow = rect.bottom - (containerRect.bottom - hideThreshold);
      hiddenAmount = Math.max(hiddenAmount, Math.min(overflow, toolbarHeight));
    }

    // Полностью скрываем если выделение вне видимой области
    if (rect.bottom < containerRect.top || rect.top > containerRect.bottom) {
      setIsVisible(false);
      setIsHidden(false);
      return;
    }

    // Позиционируем тулбар над выделением (viewport координаты для fixed)
    const toolbarWidth = 300;
    
    let x = rect.left + (rect.width / 2) - (toolbarWidth / 2);
    let y = rect.top - toolbarHeight - 8;

    // Проверяем границы viewport
    if (x < 10) x = 10;
    if (x + toolbarWidth > window.innerWidth - 10) {
      x = window.innerWidth - toolbarWidth - 10;
    }
    if (y < 10) {
      y = rect.bottom + 8; // Показываем снизу если сверху нет места
    }

    setPosition({ x, y });
    setIsVisible(true);
    setIsHidden(hiddenAmount >= toolbarHeight);
  }, [editor]);

  useEffect(() => {
    return mergeRegister(
      editor.registerUpdateListener(() => {
        updateToolbar();
      }),
    );
  }, [editor, updateToolbar]);

  useEffect(() => {
    const handleMouseUp = (e: MouseEvent) => {
      // Проверяем, что клик был вне тулбара
      if (toolbarRef.current && !toolbarRef.current.contains(e.target as Node)) {
        setTimeout(updateToolbar, 10);
      }
    };

    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        if (showLinkModal) {
          setShowLinkModal(false);
        } else {
          setIsVisible(false);
        }
      }
    };

    // Обновляем позицию при скролле
    const handleScroll = () => {
      if (isVisible) {
        updateToolbar();
      }
    };

    document.addEventListener('mouseup', handleMouseUp);
    document.addEventListener('keydown', handleKeyDown);
    window.addEventListener('scroll', handleScroll, true); // capture phase для всех скроллящихся элементов
    window.addEventListener('resize', updateToolbar);

    return () => {
      document.removeEventListener('mouseup', handleMouseUp);
      document.removeEventListener('keydown', handleKeyDown);
      window.removeEventListener('scroll', handleScroll, true);
      window.removeEventListener('resize', updateToolbar);
    };
  }, [updateToolbar, showLinkModal, isVisible]);

  // Форматирование текста
  const formatText = useCallback((format: TextFormatType) => {
    editor.dispatchCommand(FORMAT_TEXT_COMMAND, format);
  }, [editor]);

  // Вставка списка
  const insertList = useCallback((type: 'bullet' | 'number') => {
    if (type === 'bullet') {
      editor.dispatchCommand(INSERT_UNORDERED_LIST_COMMAND, undefined);
    } else {
      editor.dispatchCommand(INSERT_ORDERED_LIST_COMMAND, undefined);
    }
  }, [editor]);

  // Открытие модального окна для ссылки
  const openLinkModal = useCallback((existingUrl?: string) => {
    setEditingLinkUrl(existingUrl);
    setShowLinkModal(true);
  }, []);

  // Добавление/редактирование ссылки
  const handleLinkSubmit = useCallback((url: string) => {
    editor.dispatchCommand(TOGGLE_LINK_COMMAND, { url, target: '_blank' });
    setShowLinkModal(false);
    setEditingLinkUrl(undefined);
  }, [editor]);

  // Удаление ссылки
  const removeLink = useCallback(() => {
    editor.dispatchCommand(TOGGLE_LINK_COMMAND, null);
    setIsVisible(false);
  }, [editor]);

  // Открытие ссылки
  const openLink = useCallback(() => {
    if (selectionInfo.linkUrl) {
      window.open(selectionInfo.linkUrl, '_blank', 'noopener,noreferrer');
    }
  }, [selectionInfo.linkUrl]);

  // Копирование кода
  const copyCode = useCallback(() => {
    const selection = window.getSelection();
    if (selection) {
      navigator.clipboard.writeText(selection.toString());
    }
  }, []);

  // Добавление комментария (заглушка для будущего функционала)
  const addComment = useCallback(() => {
    const selection = window.getSelection();
    if (selection) {
      const text = selection.toString();
      console.log('Add comment for:', text);
      // TODO: Реализовать функционал комментариев
    }
  }, []);

  // Рендер тулбара для текстового контекста
  const renderTextContext = () => (
    <>
      {/* Группа inline-форматирования */}
      <ButtonGroup label="Форматирование">
        <ToolbarButton
          command={TEXT_FORMAT_COMMANDS.bold}
          isActive={selectionInfo.hasFormat.bold}
          onClick={() => formatText('bold')}
        />
        <ToolbarButton
          command={TEXT_FORMAT_COMMANDS.italic}
          isActive={selectionInfo.hasFormat.italic}
          onClick={() => formatText('italic')}
        />
        <ToolbarButton
          command={TEXT_FORMAT_COMMANDS.underline}
          isActive={selectionInfo.hasFormat.underline}
          onClick={() => formatText('underline')}
        />
        <ToolbarButton
          command={TEXT_FORMAT_COMMANDS.code}
          isActive={selectionInfo.hasFormat.code}
          onClick={() => formatText('code')}
        />
      </ButtonGroup>

      <Separator />

      {/* Группа действий */}
      <ButtonGroup label="Действия">
        <ToolbarButton
          command={SPECIAL_BLOCK_COMMANDS.link}
          onClick={() => openLinkModal()}
        />
        <ToolbarButton
          command={COMMENT_COMMANDS.addComment}
          onClick={addComment}
        />
      </ButtonGroup>
    </>
  );

  // Рендер тулбара для контекста ссылки
  const renderLinkContext = () => (
    <>
      <ButtonGroup label="Ссылка">
        <ToolbarButton
          command={LINK_CONTEXT_COMMANDS.editLink}
          onClick={() => openLinkModal(selectionInfo.linkUrl)}
        />
        <ToolbarButton
          command={LINK_CONTEXT_COMMANDS.removeLink}
          onClick={removeLink}
        />
        <ToolbarButton
          command={LINK_CONTEXT_COMMANDS.openLink}
          onClick={openLink}
          isDisabled={!selectionInfo.linkUrl}
        />
      </ButtonGroup>
    </>
  );

  // Рендер тулбара для контекста кода
  const renderCodeContext = () => (
    <>
      <ButtonGroup label="Код">
        <ToolbarButton
          command={TEXT_FORMAT_COMMANDS.bold}
          isActive={selectionInfo.hasFormat.bold}
          onClick={() => formatText('bold')}
        />
        <ToolbarButton
          command={TEXT_FORMAT_COMMANDS.italic}
          isActive={selectionInfo.hasFormat.italic}
          onClick={() => formatText('italic')}
        />
      </ButtonGroup>

      <Separator />

      <ButtonGroup label="Действия">
        <ToolbarButton
          command={COMMENT_COMMANDS.addComment}
          onClick={addComment}
        />
      </ButtonGroup>
    </>
  );

  // Рендерим toolbar в body через портал
  return (
    <>
      {isVisible && createPortal(
        <div
          ref={toolbarRef}
          className={`${styles.toolbar} ${isHidden ? styles.hidden : ''}`}
          style={{
            left: position.x,
            top: position.y,
          }}
        >
          {selectionInfo.context === 'text' && renderTextContext()}
          {selectionInfo.context === 'link' && renderLinkContext()}
          {selectionInfo.context === 'code' && renderCodeContext()}
        </div>,
        document.body
      )}
      
      {/* Модальное окно для редактирования ссылки */}
      {showLinkModal && (
        <LinkEditorModal
          initialUrl={editingLinkUrl}
          onSubmit={handleLinkSubmit}
          onCancel={() => {
            setShowLinkModal(false);
            setEditingLinkUrl(undefined);
          }}
        />
      )}
    </>
  );
}

export default FloatingTextFormatToolbarPlugin;