import React, { useState, FC, memo } from 'react';
import { Prism as SyntaxHighlighter } from 'react-syntax-highlighter';
import { darcula, oneLight } from 'react-syntax-highlighter/dist/esm/styles/prism';
import toast from 'react-hot-toast';
import { Copy, Check, FileCode2 } from 'lucide-react';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { useThemeStore } from '../../../state/useThemeStore';
import styles from './CodeBlock.module.css';

interface CodeBlockProps {
  language: string;
  children: string;
  filePath?: string;
  highlightTerm?: string;
}

export const CodeBlock: FC<CodeBlockProps> = memo(({ language, children, filePath, highlightTerm = '' }) => {
  const [isCopied, setIsCopied] = useState(false);
  const colorMode = useThemeStore(state => state.colorMode);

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
