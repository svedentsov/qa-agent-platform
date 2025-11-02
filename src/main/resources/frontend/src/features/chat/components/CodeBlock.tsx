import React, { useState, FC, memo, ReactNode, useRef } from 'react';
import { Prism as SyntaxHighlighter } from 'react-syntax-highlighter';
import { darcula } from 'react-syntax-highlighter/dist/esm/styles/prism';
import toast from 'react-hot-toast';
import { Copy, Check, FileCode2 } from 'lucide-react';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './CodeBlock.module.css';

/**
 * @interface CodeBlockProps
 * @description Пропсы для компонента CodeBlock.
 */
interface CodeBlockProps {
  language: string;
  children: string;
  filePath?: string;
  highlightTerm?: string;
}

/**
 * Компонент для отображения блоков кода с подсветкой синтаксиса, путем к файлу и кнопкой копирования.
 * Форма скругления управляется хуком `useSuperellipse`.
 * @param {CodeBlockProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
export const CodeBlock: FC<CodeBlockProps> = memo(({ language, children, filePath, highlightTerm = '' }) => {
  const [isCopied, setIsCopied] = useState(false);
  const wrapperRef = useRef<HTMLDivElement>(null);
  const filePathRef = useRef<HTMLDivElement>(null);
  const copyButtonRef = useRef<HTMLButtonElement>(null);
  useSuperellipse(wrapperRef);
  useSuperellipse(filePathRef);
  useSuperellipse(copyButtonRef);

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
    <div ref={wrapperRef} className={`${styles.codeBlockWrapper} ${containerStyles.container}`}>
      <div className={styles.codeHeader}>
        <div className={styles.headerLeft}>
          {filePath && (
            <div ref={filePathRef} className={`${styles.filePath} ${containerStyles.container}`} title={filePath}>
                <FileCode2 size={14} />
                <span>{filePath.split('/').pop()}</span>
            </div>
          )}
          <span>{language}</span>
        </div>
        <button
          ref={copyButtonRef}
          className={`${styles.btnCopy} ${containerStyles.container}`}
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
