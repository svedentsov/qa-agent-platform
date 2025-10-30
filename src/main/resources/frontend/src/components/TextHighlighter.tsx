import React, { useMemo, Children, isValidElement, ReactNode } from 'react';

/**
 * Экранирует специальные символы в строке для использования в регулярном выражении.
 * @param {string} text - Исходная строка.
 * @returns {string} Экранированная строка.
 */
const escapeRegex = (text: string): string => {
  return text.replace(/[-[\]{}()*+?.,\\^$|#\s]/g, '\\$&');
};

/**
 * @interface TextHighlighterProps
 * @description Пропсы для компонента TextHighlighter.
 */
interface TextHighlighterProps {
  /** @param {ReactNode} children - Текст или React-узлы для поиска и подсветки. */
  children: ReactNode;
  /** @param {string} highlight - Поисковый запрос для подсветки. */
  highlight: string;
}

/**
 * Рекурсивный компонент для подсветки совпадений в тексте или в дочерних React-узлах.
 * Сначала ищет полное совпадение фразы, а при неудаче — совпадения отдельных слов.
 * @param {TextHighlighterProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const TextHighlighter: React.FC<TextHighlighterProps> = ({ children, highlight }) => {
  const highlightRegex = useMemo(() => {
    const trimmedHighlight = highlight.trim();
    if (!trimmedHighlight) {
      return null;
    }
    // Сначала создаем regex для поиска всей фразы целиком
    const phraseRegex = new RegExp(`(${escapeRegex(trimmedHighlight)})`, 'gi');
    // Затем создаем regex для поиска отдельных слов, если фраза не найдена
    const wordRegex = new RegExp(`(${trimmedHighlight.split(/\s+/).map(escapeRegex).join('|')})`, 'gi');

    return { phraseRegex, wordRegex };
  }, [highlight]);

  const highlightChildren = (node: ReactNode): ReactNode => {
    if (!highlightRegex) {
      return node;
    }

    return Children.map(node, child => {
      if (typeof child === 'string') {
        // Проверяем сначала на совпадение целой фразы
        if (highlightRegex.phraseRegex.test(child)) {
          return child.split(highlightRegex.phraseRegex).filter(part => part).map((part, index) =>
            highlightRegex.phraseRegex.test(part) ? <mark key={index}>{part}</mark> : part
          );
        }
        // Если фраза не найдена, ищем отдельные слова
        return child.split(highlightRegex.wordRegex).filter(part => part).map((part, index) =>
            highlightRegex.wordRegex.test(part) ? <mark key={index}>{part}</mark> : part
        );
      }

      if (isValidElement(child) && child.props.children) {
        return React.cloneElement(child, {
          ...child.props,
          children: highlightChildren(child.props.children),
        });
      }

      return child;
    });
  };

  return <>{highlightChildren(children)}</>;
};
