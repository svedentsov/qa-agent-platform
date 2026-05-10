import React, { useState, FC, memo } from 'react';
import { Prism as SyntaxHighlighter } from 'react-syntax-highlighter';
import { darcula, oneLight } from 'react-syntax-highlighter/dist/esm/styles/prism';
import toast from 'react-hot-toast';
import { Copy, Check, CodeXml, FileCode2 } from 'lucide-react';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { useThemeStore } from '../../../state/useThemeStore';
import styles from './CodeBlock.module.css';

const LANGUAGE_LABELS: Record<string, string> = {
  bash: 'Bash',
  css: 'CSS',
  dockerfile: 'Dockerfile',
  go: 'Go',
  html: 'HTML',
  java: 'Java',
  javascript: 'JavaScript',
  js: 'JavaScript',
  json: 'JSON',
  kotlin: 'Kotlin',
  markdown: 'Markdown',
  mermaid: 'Mermaid',
  md: 'Markdown',
  plaintext: 'Plain Text',
  py: 'Python',
  python: 'Python',
  rust: 'Rust',
  sh: 'Bash',
  shell: 'Bash',
  sql: 'SQL',
  text: 'Plain Text',
  ts: 'TypeScript',
  tsx: 'TSX',
  typescript: 'TypeScript',
  xml: 'XML',
  yaml: 'YAML',
  yml: 'YAML',
};

interface CodeBlockProps {
  language: string;
  children: string;
  filePath?: string;
  highlightTerm?: string;
}

function normalizeLanguageId(language: string): string {
  const normalized = language.trim().toLowerCase();
  return normalized || 'plaintext';
}

function getLanguageLabel(language: string): string {
  return LANGUAGE_LABELS[language] ?? language.toUpperCase();
}

export const CodeBlock: FC<CodeBlockProps> = memo(({ language, children, filePath, highlightTerm = '' }) => {
  const [isCopied, setIsCopied] = useState(false);
  const colorMode = useThemeStore(state => state.colorMode);
  const normalizedLanguage = normalizeLanguageId(language);
  const languageLabel = getLanguageLabel(normalizedLanguage);
  const highlightedLanguage = ['bash', 'sh', 'shell'].includes(normalizedLanguage) ? 'text' : normalizedLanguage;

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
    <div
      className={styles.codeBlockWrapper}
      data-language={normalizedLanguage}
      data-language-label={languageLabel}
    >
      <div className={styles.codeHeader}>
        <div className={styles.headerLeft}>
          <CodeXml className={styles.codeGlyph} size={14} aria-hidden="true" />
          {filePath && (
            <div className={styles.filePath} title={filePath}>
                <FileCode2 size={14} />
                <span>{filePath.split('/').pop()}</span>
            </div>
          )}
          <span className={styles.languageLabel}>{languageLabel}</span>
        </div>
        <button
          className={styles.btnCopy}
          onClick={handleCopy}
          title="Скопировать код"
          aria-label={isCopied ? "Код скопирован" : "Скопировать код"}
          aria-live="polite"
        >
          <Icon size={14} />
        </button>
      </div>
      <SyntaxHighlighter
        style={codeStyle}
        language={highlightedLanguage}
        PreTag="div"
        className={styles.syntaxHighlighter}
        codeTagProps={{ component: CodeTag } as any}
      >
        {String(children).replace(/\n$/, '')}
      </SyntaxHighlighter>
    </div>
  );
});
