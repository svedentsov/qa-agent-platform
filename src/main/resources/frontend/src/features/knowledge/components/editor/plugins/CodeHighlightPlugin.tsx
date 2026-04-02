/**
 * Плагин подсветки синтаксиса кода с использованием react-syntax-highlighter
 */
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import { useEffect, useState, useCallback, useMemo } from 'react';
import { $getSelection, $isRangeSelection, $createParagraphNode } from 'lexical';
import { $createCodeNode, $isCodeNode, CodeNode, CodeHighlightNode } from '@lexical/code';
import { $setBlocksType } from '@lexical/selection';
import { mergeRegister } from '@lexical/utils';
import {
  $createNodeSelection,
  $getNodeByKey,
  $setSelection,
  COMMAND_PRIORITY_LOW,
  KEY_ARROW_DOWN_COMMAND,
  KEY_ARROW_UP_COMMAND,
  KEY_ENTER_COMMAND,
  KEY_ESCAPE_COMMAND,
  createCommand,
  LexicalCommand,
  NodeKey,
} from 'lexical';
import { Light as SyntaxHighlighter } from 'react-syntax-highlighter';
import { 
  oneLight, 
  oneDark,
  vscDarkPlus,
  vs 
} from 'react-syntax-highlighter/dist/esm/styles/hljs';

// Импорт языков для подсветки
import js from 'react-syntax-highlighter/dist/esm/languages/hljs/javascript';
import ts from 'react-syntax-highlighter/dist/esm/languages/hljs/typescript';
import python from 'react-syntax-highlighter/dist/esm/languages/hljs/python';
import java from 'react-syntax-highlighter/dist/esm/languages/hljs/java';
import kotlin from 'react-syntax-highlighter/dist/esm/languages/hljs/kotlin';
import go from 'react-syntax-highlighter/dist/esm/languages/hljs/go';
import rust from 'react-syntax-highlighter/dist/esm/languages/hljs/rust';
import sql from 'react-syntax-highlighter/dist/esm/languages/hljs/sql';
import json from 'react-syntax-highlighter/dist/esm/languages/hljs/json';
import xml from 'react-syntax-highlighter/dist/esm/languages/hljs/xml';
import yaml from 'react-syntax-highlighter/dist/esm/languages/hljs/yaml';
import markdown from 'react-syntax-highlighter/dist/esm/languages/hljs/markdown';
import bash from 'react-syntax-highlighter/dist/esm/languages/hljs/bash';
import css from 'react-syntax-highlighter/dist/esm/languages/hljs/css';
import dockerfile from 'react-syntax-highlighter/dist/esm/languages/hljs/dockerfile';

// Регистрация языков
SyntaxHighlighter.registerLanguage('javascript', js);
SyntaxHighlighter.registerLanguage('js', js);
SyntaxHighlighter.registerLanguage('typescript', ts);
SyntaxHighlighter.registerLanguage('ts', ts);
SyntaxHighlighter.registerLanguage('python', python);
SyntaxHighlighter.registerLanguage('py', python);
SyntaxHighlighter.registerLanguage('java', java);
SyntaxHighlighter.registerLanguage('kotlin', kotlin);
SyntaxHighlighter.registerLanguage('kt', kotlin);
SyntaxHighlighter.registerLanguage('go', go);
SyntaxHighlighter.registerLanguage('rust', rust);
SyntaxHighlighter.registerLanguage('sql', sql);
SyntaxHighlighter.registerLanguage('json', json);
SyntaxHighlighter.registerLanguage('xml', xml);
SyntaxHighlighter.registerLanguage('html', xml);
SyntaxHighlighter.registerLanguage('yaml', yaml);
SyntaxHighlighter.registerLanguage('yml', yaml);
SyntaxHighlighter.registerLanguage('markdown', markdown);
SyntaxHighlighter.registerLanguage('md', markdown);
SyntaxHighlighter.registerLanguage('bash', bash);
SyntaxHighlighter.registerLanguage('shell', bash);
SyntaxHighlighter.registerLanguage('sh', bash);
SyntaxHighlighter.registerLanguage('css', css);
SyntaxHighlighter.registerLanguage('dockerfile', dockerfile);

// Поддерживаемые языки
export const SUPPORTED_LANGUAGES = [
  { value: 'javascript', label: 'JavaScript', aliases: ['js'] },
  { value: 'typescript', label: 'TypeScript', aliases: ['ts'] },
  { value: 'python', label: 'Python', aliases: ['py'] },
  { value: 'java', label: 'Java', aliases: [] },
  { value: 'kotlin', label: 'Kotlin', aliases: ['kt'] },
  { value: 'go', label: 'Go', aliases: [] },
  { value: 'rust', label: 'Rust', aliases: [] },
  { value: 'sql', label: 'SQL', aliases: [] },
  { value: 'json', label: 'JSON', aliases: [] },
  { value: 'xml', label: 'XML/HTML', aliases: ['html'] },
  { value: 'yaml', label: 'YAML', aliases: ['yml'] },
  { value: 'markdown', label: 'Markdown', aliases: ['md'] },
  { value: 'bash', label: 'Bash/Shell', aliases: ['shell', 'sh'] },
  { value: 'css', label: 'CSS', aliases: [] },
  { value: 'dockerfile', label: 'Dockerfile', aliases: [] },
  { value: 'plaintext', label: 'Plain Text', aliases: ['text'] },
] as const;

export type Language = typeof SUPPORTED_LANGUAGES[number]['value'];

// Команда для вставки блока кода
export const INSERT_CODE_BLOCK_COMMAND: LexicalCommand<string | undefined> = createCommand(
  'INSERT_CODE_BLOCK_COMMAND',
);

// Команда для изменения языка
export const CHANGE_CODE_LANGUAGE_COMMAND: LexicalCommand<{
  codeNodeKey: NodeKey;
  language: string;
}> = createCommand('CHANGE_CODE_LANGUAGE_COMMAND');

/**
 * Определение языка по имени файла или расширению
 */
export function detectLanguage(filename: string): Language {
  const ext = filename.split('.').pop()?.toLowerCase() || '';
  
  for (const lang of SUPPORTED_LANGUAGES) {
    if (lang.value === ext || lang.aliases.includes(ext)) {
      return lang.value;
    }
  }
  
  return 'plaintext';
}

/**
 * Получить нормализованное имя языка
 */
export function normalizeLanguage(language: string): Language {
  const normalized = language.toLowerCase();
  
  for (const lang of SUPPORTED_LANGUAGES) {
    if (lang.value === normalized || lang.aliases.includes(normalized)) {
      return lang.value;
    }
  }
  
  return 'plaintext';
}

/**
 * Плагин подсветки кода
 */
export function CodeHighlightPlugin(): null {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    return mergeRegister(
      // Обработка вставки блока кода
      editor.registerCommand(
        INSERT_CODE_BLOCK_COMMAND,
        (language) => {
          editor.update(() => {
            const selection = $getSelection();
            if (!$isRangeSelection(selection)) return;

            const codeNode = $createCodeNode(language || 'plaintext');
            selection.insertNodes([codeNode]);
          });
          return true;
        },
        COMMAND_PRIORITY_LOW,
      ),
      
      // Обработка изменения языка
      editor.registerCommand(
        CHANGE_CODE_LANGUAGE_COMMAND,
        ({ codeNodeKey, language }) => {
          editor.update(() => {
            const codeNode = $getNodeByKey(codeNodeKey);
            if ($isCodeNode(codeNode)) {
              codeNode.setLanguage(normalizeLanguage(language));
            }
          });
          return true;
        },
        COMMAND_PRIORITY_LOW,
      ),
    );
  }, [editor]);

  return null;
}

export default CodeHighlightPlugin;