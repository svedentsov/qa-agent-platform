/**
 * Единые константы для редактора
 * Названия, иконки, горячие клавиши - всё в одном месте для унификации
 */
import {
  Bold,
  Italic,
  Underline,
  Strikethrough,
  Code,
  Heading1,
  Heading2,
  Heading3,
  List,
  ListOrdered,
  CheckSquare,
  Quote,
  Link,
  Link2Off,
  ExternalLink,
  Minus,
  Table,
  Code2,
  Undo2,
  Redo2,
  Pilcrow,
  AlignLeft,
  AlignCenter,
  AlignRight,
  AlignJustify,
  AtSign,
  Hash,
  FileVideo,
  MessageSquare,
  Copy,
  FileText,
  type LucideIcon,
} from 'lucide-react';
import type { HeadingTagType } from '@lexical/rich-text';

/**
 * Базовый интерфейс для команды форматирования
 */
export interface FormatCommand {
  /** Уникальный ключ */
  key: string;
  /** Название на русском */
  label: string;
  /** Название на английском (для keywords) */
  labelEn: string;
  /** Иконка из lucide-react */
  icon: LucideIcon;
  /** Горячая клавиша (для отображения) */
  shortcut?: string;
  /** Markdown shortcut */
  markdownShortcut?: string;
  /** Ключевые слова для поиска */
  keywords: string[];
}

/**
 * Форматирование текста (inline)
 */
export const TEXT_FORMAT_COMMANDS: Record<string, FormatCommand> = {
  bold: {
    key: 'bold',
    label: 'Жирный',
    labelEn: 'Bold',
    icon: Bold,
    shortcut: 'Ctrl+B',
    keywords: ['bold', 'жирный', 'жир'],
  },
  italic: {
    key: 'italic',
    label: 'Курсив',
    labelEn: 'Italic',
    icon: Italic,
    shortcut: 'Ctrl+I',
    keywords: ['italic', 'курсив', 'наклонный'],
  },
  underline: {
    key: 'underline',
    label: 'Подчёркнутый',
    labelEn: 'Underline',
    icon: Underline,
    shortcut: 'Ctrl+U',
    keywords: ['underline', 'подчёркнутый', 'подчерк'],
  },
  strikethrough: {
    key: 'strikethrough',
    label: 'Зачёркнутый',
    labelEn: 'Strikethrough',
    icon: Strikethrough,
    keywords: ['strikethrough', 'зачёркнутый', 'зачерк'],
  },
  code: {
    key: 'code',
    label: 'Код',
    labelEn: 'Inline Code',
    icon: Code,
    shortcut: 'Ctrl+`',
    keywords: ['code', 'inline', 'код', 'инлайн'],
  },
};

/**
 * Типы блоков
 */
export const BLOCK_TYPE_COMMANDS: Record<string, FormatCommand & { headingTag?: HeadingTagType }> = {
  paragraph: {
    key: 'paragraph',
    label: 'Обычный текст',
    labelEn: 'Paragraph',
    icon: Pilcrow,
    shortcut: 'Ctrl+Alt+0',
    keywords: ['paragraph', 'text', 'normal', 'p', 'текст', 'абзац', 'параграф', 'обычный'],
  },
  h1: {
    key: 'h1',
    label: 'Заголовок 1',
    labelEn: 'Heading 1',
    icon: Heading1,
    headingTag: 'h1',
    shortcut: 'Ctrl+Alt+1',
    markdownShortcut: '#',
    keywords: ['heading', 'header', 'h1', 'title', 'заголовок'],
  },
  h2: {
    key: 'h2',
    label: 'Заголовок 2',
    labelEn: 'Heading 2',
    icon: Heading2,
    headingTag: 'h2',
    shortcut: 'Ctrl+Alt+2',
    markdownShortcut: '##',
    keywords: ['heading', 'header', 'h2', 'subtitle', 'заголовок', 'подзаголовок'],
  },
  h3: {
    key: 'h3',
    label: 'Заголовок 3',
    labelEn: 'Heading 3',
    icon: Heading3,
    headingTag: 'h3',
    shortcut: 'Ctrl+Alt+3',
    markdownShortcut: '###',
    keywords: ['heading', 'header', 'h3', 'заголовок'],
  },
};

/**
 * Списки
 */
export const LIST_COMMANDS: Record<string, FormatCommand> = {
  bullet: {
    key: 'bullet',
    label: 'Маркированный список',
    labelEn: 'Bullet List',
    icon: List,
    shortcut: 'Ctrl+Shift+7',
    markdownShortcut: '-',
    keywords: ['bulleted', 'list', 'unordered', 'ul', 'dot', 'список', 'маркированный'],
  },
  number: {
    key: 'number',
    label: 'Нумерованный список',
    labelEn: 'Numbered List',
    icon: ListOrdered,
    shortcut: 'Ctrl+Shift+8',
    markdownShortcut: '1.',
    keywords: ['numbered', 'list', 'ordered', 'ol', 'список', 'нумерованный'],
  },
  check: {
    key: 'check',
    label: 'Чек-лист',
    labelEn: 'Check List',
    icon: CheckSquare,
    shortcut: 'Ctrl+Shift+9',
    markdownShortcut: '[]',
    keywords: ['check', 'list', 'todo', 'checkbox', 'список', 'задач', 'чек', 'чек-лист'],
  },
};

/**
 * Специальные блоки
 */
export const SPECIAL_BLOCK_COMMANDS: Record<string, FormatCommand> = {
  quote: {
    key: 'quote',
    label: 'Цитата',
    labelEn: 'Quote',
    icon: Quote,
    shortcut: 'Ctrl+Shift+Q',
    markdownShortcut: '>',
    keywords: ['quote', 'blockquote', 'citation', 'цитата'],
  },
  codeBlock: {
    key: 'codeBlock',
    label: 'Блок кода',
    labelEn: 'Code Block',
    icon: Code2,
    shortcut: 'Ctrl+Alt+C',
    markdownShortcut: '```',
    keywords: ['code', 'block', 'programming', 'snippet', 'код', 'блок'],
  },
  divider: {
    key: 'divider',
    label: 'Разделитель',
    labelEn: 'Divider',
    icon: Minus,
    markdownShortcut: '---',
    keywords: ['divider', 'horizontal', 'rule', 'hr', 'separator', 'разделитель', 'линия'],
  },
  table: {
    key: 'table',
    label: 'Таблица',
    labelEn: 'Table',
    icon: Table,
    keywords: ['table', 'таблица'],
  },
  link: {
    key: 'link',
    label: 'Ссылка',
    labelEn: 'Link',
    icon: Link,
    shortcut: 'Ctrl+K',
    keywords: ['link', 'url', 'ссылка', 'гиперссылка'],
  },
};

/**
 * Выравнивание текста
 */
export const ALIGNMENT_COMMANDS: Record<string, FormatCommand> = {
  left: {
    key: 'left',
    label: 'По левому краю',
    labelEn: 'Align Left',
    icon: AlignLeft,
    shortcut: 'Ctrl+Shift+L',
    keywords: ['align', 'left', 'выравнивание', 'лево', 'левый'],
  },
  center: {
    key: 'center',
    label: 'По центру',
    labelEn: 'Align Center',
    icon: AlignCenter,
    shortcut: 'Ctrl+Shift+E',
    keywords: ['align', 'center', 'выравнивание', 'центр', 'середина'],
  },
  right: {
    key: 'right',
    label: 'По правому краю',
    labelEn: 'Align Right',
    icon: AlignRight,
    shortcut: 'Ctrl+Shift+R',
    keywords: ['align', 'right', 'выравнивание', 'право', 'правый'],
  },
  justify: {
    key: 'justify',
    label: 'По ширине',
    labelEn: 'Justify',
    icon: AlignJustify,
    shortcut: 'Ctrl+Shift+J',
    keywords: ['align', 'justify', 'выравнивание', 'ширина', 'по ширине'],
  },
};

/**
 * Расширяемые элементы (плагины)
 * Можно включать/отключать через конфигурацию редактора
 */
export const EXTENSIBLE_COMMANDS: Record<string, FormatCommand & { enabled?: boolean }> = {
  mention: {
    key: 'mention',
    label: 'Упоминание',
    labelEn: 'Mention',
    icon: AtSign,
    shortcut: '@',
    markdownShortcut: '@',
    keywords: ['mention', 'user', 'at', 'упоминание', 'пользователь'],
    enabled: true,
  },
  hashtag: {
    key: 'hashtag',
    label: 'Хэштег',
    labelEn: 'Hashtag',
    icon: Hash,
    shortcut: '#',
    markdownShortcut: '#',
    keywords: ['hashtag', 'tag', 'хэштег', 'тег'],
    enabled: true,
  },
  embed: {
    key: 'embed',
    label: 'Встраивание',
    labelEn: 'Embed',
    icon: FileVideo,
    shortcut: '/embed',
    keywords: ['embed', 'video', 'iframe', 'видео', 'встраивание'],
    enabled: false, // По умолчанию отключён
  },
};

/**
 * Конфигурация редактора для расширяемости
 */
export interface EditorConfig {
  /** Включённые расширяемые элементы */
  enabledExtensions: string[];
  /** Кастомные команды */
  customCommands?: FormatCommand[];
}

/**
 * Конфигурация по умолчанию
 */
export const DEFAULT_EDITOR_CONFIG: EditorConfig = {
  enabledExtensions: ['mention', 'hashtag'],
};

/**
 * Команды для работы с Markdown
 */
export const MARKDOWN_COMMANDS: Record<string, FormatCommand> = {
  convertFromMarkdown: {
    key: 'convertFromMarkdown',
    label: 'Конвертировать из Markdown',
    labelEn: 'Convert From Markdown',
    icon: FileText,
    keywords: ['markdown', 'convert', 'import', 'маркдаун', 'конвертировать', 'импорт'],
  },
};

/**
 * История (Undo/Redo)
 */
export const HISTORY_COMMANDS: Record<string, FormatCommand> = {
  undo: {
    key: 'undo',
    label: 'Отменить',
    labelEn: 'Undo',
    icon: Undo2,
    shortcut: 'Ctrl+Z',
    keywords: ['undo', 'отменить', 'назад'],
  },
  redo: {
    key: 'redo',
    label: 'Повторить',
    labelEn: 'Redo',
    icon: Redo2,
    shortcut: 'Ctrl+Shift+Z',
    keywords: ['redo', 'повторить', 'вперёд'],
  },
};

/**
 * Все команды для ComponentPicker
 */
export const ALL_PICKER_COMMANDS = [
  ...Object.values(BLOCK_TYPE_COMMANDS),
  ...Object.values(LIST_COMMANDS),
  ...Object.values(SPECIAL_BLOCK_COMMANDS),
];

/**
 * Группы кнопок для тулбара
 */
export const TOOLBAR_GROUPS = {
  textFormat: ['bold', 'italic', 'underline', 'strikethrough', 'code'] as const,
  lists: ['bullet', 'number', 'check'] as const,
  blocks: ['quote', 'link', 'divider'] as const,
  insert: ['table', 'codeBlock'] as const,
  history: ['undo', 'redo'] as const,
  alignment: ['left', 'center', 'right', 'justify'] as const,
};

/**
 * Команды для работы со ссылками (контекстное меню ссылки)
 */
export const LINK_CONTEXT_COMMANDS: Record<string, FormatCommand> = {
  editLink: {
    key: 'editLink',
    label: 'Редактировать ссылку',
    labelEn: 'Edit Link',
    icon: Link,
    keywords: ['edit', 'link', 'изменить', 'ссылка'],
  },
  removeLink: {
    key: 'removeLink',
    label: 'Удалить ссылку',
    labelEn: 'Remove Link',
    icon: Link2Off,
    keywords: ['remove', 'unlink', 'удалить', 'ссылка'],
  },
  openLink: {
    key: 'openLink',
    label: 'Открыть ссылку',
    labelEn: 'Open Link',
    icon: ExternalLink,
    keywords: ['open', 'link', 'открыть', 'ссылка'],
  },
};

/**
 * Команды для работы с кодом (контекстное меню кода)
 */
export const CODE_CONTEXT_COMMANDS: Record<string, FormatCommand> = {
  copyCode: {
    key: 'copyCode',
    label: 'Копировать код',
    labelEn: 'Copy Code',
    icon: Copy,
    shortcut: 'Ctrl+C',
    keywords: ['copy', 'code', 'копировать', 'код'],
  },
};

/**
 * Команды для комментариев/аннотаций
 */
export const COMMENT_COMMANDS: Record<string, FormatCommand> = {
  addComment: {
    key: 'addComment',
    label: 'Комментарий',
    labelEn: 'Comment',
    icon: MessageSquare,
    keywords: ['comment', 'annotation', 'комментарий', 'примечание'],
  },
};

/**
 * Группы кнопок для Floating Toolbar
 */
export const FLOATING_TOOLBAR_GROUPS = {
  inlineFormat: ['bold', 'italic', 'underline', 'code'] as const,
  structure: ['bullet', 'number'] as const,
  actions: ['link', 'addComment'] as const,
  linkContext: ['editLink', 'removeLink', 'openLink'] as const,
  codeContext: ['copyCode'] as const,
} as const;

/**
 * Получить команду по ключу
 */
export function getCommand(key: string): FormatCommand | undefined {
  return (
    TEXT_FORMAT_COMMANDS[key] ||
    BLOCK_TYPE_COMMANDS[key] ||
    LIST_COMMANDS[key] ||
    SPECIAL_BLOCK_COMMANDS[key] ||
    ALIGNMENT_COMMANDS[key] ||
    HISTORY_COMMANDS[key] ||
    LINK_CONTEXT_COMMANDS[key] ||
    CODE_CONTEXT_COMMANDS[key] ||
    COMMENT_COMMANDS[key]
  );
}
