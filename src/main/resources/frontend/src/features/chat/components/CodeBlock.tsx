import React, { useState, FC, memo } from 'react';
import { Prism as SyntaxHighlighter } from 'react-syntax-highlighter';
import { darcula, oneLight } from 'react-syntax-highlighter/dist/esm/styles/prism';
import toast from 'react-hot-toast';
import { Copy, Check, FileCode2 } from 'lucide-react';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { useThemeStore } from '../../../state/useThemeStore';
import styles from './CodeBlock.module.css';

/**
 * @interface CodeBlockProps
 * @description Пропсы для компонента CodeBlock.
 */
interface CodeBlockProps {
  /** @param {string} language - Язык программирования для подсветки синтаксиса. */
  language: string;
  /** @param {string} children - Строка с кодом для отображения. */
  children: string;
  /** @param {string} [filePath] - Опциональный путь к файлу для отображения в заголовке. */
  filePath?: string;
  /** @param {string} [highlightTerm=''] - Опциональная строка для подсветки внутри кода. */
  highlightTerm?: string;
}

/**
 * Компонент для отображения блоков кода с адаптивной подсветкой синтаксиса,
 * путем к файлу и кнопкой копирования. Автоматически переключает тему
 * подсветки (светлую/темную) в зависимости от глобальных настроек.
 * @param {CodeBlockProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
export const CodeBlock: FC<CodeBlockProps> = memo(({ language, children, filePath, highlightTerm = '' }) => {
  const [isCopied, setIsCopied] = useState(false);
  const colorMode = useThemeStore(state => state.colorMode);

  // Динамически выбираем стиль подсветки в зависимости от глобальной темы
  const codeStyle = colorMode === 'dark' ? darcula : oneLight;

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
        <div className={styles.headerLeft}>
          {filePath && (
            <div className={styles.filePath} title={filePath}>
                <FileCode2 size={14} />
                <span>{filePath.split('/').pop()}</span>
            </div>
          )}
          <span>{language}</span>
        </div>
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
        style={codeStyle}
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
