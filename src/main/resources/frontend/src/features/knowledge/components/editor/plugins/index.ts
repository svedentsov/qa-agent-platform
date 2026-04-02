/**
 * Экспорт всех плагинов редактора
 */

// Code Highlight
export {
  CodeHighlightPlugin,
  default as CodeHighlightPluginDefault,
  INSERT_CODE_BLOCK_COMMAND,
  CHANGE_CODE_LANGUAGE_COMMAND,
  SUPPORTED_LANGUAGES,
  detectLanguage,
  normalizeLanguage,
} from './CodeHighlightPlugin';
export type { Language } from './CodeHighlightPlugin';

// Markdown Shortcuts
export {
  MarkdownShortcutsPlugin,
  default as MarkdownShortcutsPluginDefault,
} from './MarkdownShortcutsPlugin';

// Images
export {
  ImagesPlugin,
  default as ImagesPluginDefault,
  INSERT_IMAGE_COMMAND,
  REMOVE_IMAGE_COMMAND,
  InsertImageDialog,
} from './ImagesPlugin';

// Floating Text Format Toolbar
export {
  FloatingTextFormatToolbarPlugin,
  default as FloatingTextFormatToolbarPluginDefault,
} from './FloatingTextFormatToolbarPlugin';

// Component Picker
export {
  ComponentPickerPlugin,
  default as ComponentPickerPluginDefault,
  ComponentPickerOption,
} from './ComponentPickerPlugin';

// Draggable Block
export {
  DraggableBlockPlugin,
  default as DraggableBlockPluginDefault,
} from './DraggableBlockPlugin';
