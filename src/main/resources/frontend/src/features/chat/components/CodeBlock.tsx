import React, { useState, FC, memo } from 'react';
import { Prism as SyntaxHighlighter } from 'react-syntax-highlighter';
import { darcula } from 'react-syntax-highlighter/dist/esm/styles/prism';
import toast from 'react-hot-toast';
import { Copy, Check } from 'lucide-react';
import { TextHighlighter } from '../../../components/TextHighlighter';
import styles from './CodeBlock.module.css';

/**
 * @interface CodeBlockProps
 * @description Пропсы для компонента CodeBlock.
 */
interface CodeBlockProps {
  /** @param {string} language - Язык программирования для подсветки синтаксиса. */
  language: string;
  /** @param {string} children - Код для отображения. */
  children: string;
  /** @param {string} [highlightTerm] - Опциональный поисковый запрос для подсветки. */
  highlightTerm?: string;
}

/**
 * Компонент для отображения блоков кода с подсветкой синтаксиса, кнопкой копирования и подсветкой поиска.
 * @param {CodeBlockProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
export const CodeBlock: FC<CodeBlockProps> = memo(({ language, children, highlightTerm = '' }) => {
  const [isCopied, setIsCopied] = useState(false);

  const handleCopy = () => {
    navigator.clipboard.writeText(children).then(() => {
      setIsCopied(true);
      toast.success('Скопировано в буфер обмена!');
      setTimeout(() => setIsCopied(false), 2000);
    }, () => {
      toast.error('Не удалось скопировать.');
    });
  };

  const Icon = isCopied ? Check : Copy;

  /**
   * Кастомный рендерер для тега <code>. Он оборачивает результат работы
   * SyntaxHighlighter в наш рекурсивный TextHighlighter, чтобы добавить
   * подсветку поиска поверх подсветки синтаксиса.
   */
  const CodeTag = ({ children: codeContent, ...props }: React.HTMLAttributes<HTMLElement>) => (
    <code {...props}>
      <TextHighlighter highlight={highlightTerm}>
        {codeContent}
      </TextHighlighter>
    </code>
  );

  return (
    <div className={styles.codeBlockWrapper}>
      <div className={styles.codeHeader}>
        <span>{language}</span>
        <button
          className={styles.btnCopy}
          onClick={handleCopy}
          title="Скопировать код"
          aria-label={isCopied ? "Код скопирован" : "Скопировать код"}
          aria-live="polite"
        >
          <Icon size={14} /> {isCopied ? 'Скопировано!' : 'Копировать'}
        </button>
      </div>
      <SyntaxHighlighter
        style={darcula}
        language={language}
        PreTag="div"
        className={styles.syntaxHighlighter}
        codeTagProps={{ component: CodeTag } as any}
      >
        {String(children).replace(/\n$/, '')}
      </SyntaxHighlighter>
    </div>
  );
});
