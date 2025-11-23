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
 * Рекурсивный компонент для подсветки совпадений.
 * Объединяет поиск по фразе и по словам в один проход, отдавая приоритет
 * более длинным совпадениям (фразам), что обеспечивает сплошную подсветку пробелов.
 * @param {TextHighlighterProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const TextHighlighter: React.FC<TextHighlighterProps> = ({ children, highlight }) => {
  const { splitRegex, matchRegex } = useMemo(() => {
    const trimmed = highlight.trim();
    if (!trimmed) {
      return { splitRegex: null, matchRegex: null };
    }

    // Разбиваем запрос на отдельные слова
    const words = trimmed.split(/\s+/).filter(w => w.length > 0);

    // Используем Set для уникальности терминов
    const searchTerms = new Set<string>();

    // 1. Добавляем фразу целиком, если в ней больше одного слова
    if (words.length > 1) {
        searchTerms.add(trimmed);
    }
    // 2. Добавляем отдельные слова
    words.forEach(w => searchTerms.add(w));

    // Сортируем по длине (от длинных к коротким).
    // Это критически важно: Regex "жадный", он попытается сначала найти
    // "ВЕДУЩИЙ ЭКСПЕРТ" (как единый блок), а не просто "ВЕДУЩИЙ".
    const sortedTerms = Array.from(searchTerms).sort((a, b) => b.length - a.length);

    if (sortedTerms.length === 0) {
        return { splitRegex: null, matchRegex: null };
    }

    const patternString = sortedTerms.map(escapeRegex).join('|');

    // Regex для разбиения строки (с флагом g)
    const splitRegex = new RegExp(`(${patternString})`, 'gi');
    // Regex для проверки совпадения конкретной части (без g, строгое соответствие)
    const matchRegex = new RegExp(`^(${patternString})$`, 'i');

    return { splitRegex, matchRegex };
  }, [highlight]);

  const highlightChildren = (node: ReactNode): ReactNode => {
    if (!splitRegex || !matchRegex) {
      return node;
    }

    return Children.map(node, (child) => {
      if (typeof child === 'string') {
        // split с захватывающими скобками возвращает массив, где разделители (наши совпадения) тоже включены
        return child.split(splitRegex).map((part, index) => {
            // Проверяем, является ли эта часть совпадением
            if (matchRegex.test(part)) {
                return <mark key={index}>{part}</mark>;
            }
            return part;
        });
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
