/**
 * Тема для Lexical редактора
 * Определяет CSS-классы для различных элементов редактора
 */
import { EditorThemeClasses } from 'lexical';

const theme: EditorThemeClasses = {
    // Параграф
    paragraph: 'editor-paragraph',
    
    // Заголовки
    heading: {
        h1: 'editor-heading-h1',
        h2: 'editor-heading-h2',
        h3: 'editor-heading-h3',
        h4: 'editor-heading-h4',
        h5: 'editor-heading-h5',
        h6: 'editor-heading-h6',
    },
    
    // Списки
    list: {
        nested: {
            listitem: 'editor-nested-listitem',
        },
        ol: 'editor-list-ol',
        ul: 'editor-list-ul',
        listitem: 'editor-listitem',
        listitemChecked: 'editor-listitem-checked',
        listitemUnchecked: 'editor-listitem-unchecked',
    },
    
    // Ссылки
    link: 'editor-link',
    autolink: 'editor-autolink',
    
    // Текстовое форматирование
    text: {
        bold: 'editor-text-bold',
        italic: 'editor-text-italic',
        underline: 'editor-text-underline',
        strikethrough: 'editor-text-strikethrough',
        underlineStrikethrough: 'editor-text-underline-strikethrough',
        code: 'editor-text-code',
    },
    
    // Цитаты
    quote: 'editor-quote',
    
    // Код
    code: 'editor-code',
    codeHighlight: {
        atrule: 'editor-tokenAttr',
        attrName: 'editor-tokenAttr',
        attrValue: 'editor-tokenAttr',
        comment: 'editor-tokenComment',
        decorator: 'editor-tokenDecorator',
        delimiter: 'editor-tokenDelimiter',
        keyword: 'editor-tokenKeyword',
        lineNumbers: 'editor-tokenLineNumbers',
        number: 'editor-tokenNumber',
        operator: 'editor-tokenOperator',
        property: 'editor-tokenProperty',
        punctuation: 'editor-tokenPunctuation',
        string: 'editor-tokenString',
        tag: 'editor-tokenTag',
        variable: 'editor-tokenVariable',
    },
    
    // Таблицы
    table: 'editor-table',
    tableCell: 'editor-table-cell',
    tableCellHeader: 'editor-table-cell-header',
    tableRow: 'editor-table-row',
    tableAddColumns: 'editor-table-add-columns',
    tableAddRows: 'editor-table-add-rows',
    tableCellActionButton: 'editor-table-cell-action-button',
    tableCellActionButtonContainer: 'editor-table-cell-action-button-container',
    tableCellResizer: 'editor-table-cell-resizer',
    tableCellSortedIndicator: 'editor-table-cell-sorted-indicator',
    tableResize: 'editor-table-resize',
    tableSelected: 'editor-table-selected',
    tableSelection: 'editor-table-selection',
    
    // Изображения
    image: 'editor-image',
    
    // Горизонтальная линия
    horizontalRule: 'editor-horizontal-rule',
    
    // Маркированный текст (mark)
    mark: 'editor-mark',
    
    // Hashtag
    hashtag: 'editor-hashtag',
    
    // Общие стили
    indent: 'editor-indent',
    outdent: 'editor-outdent',
};

export default theme;