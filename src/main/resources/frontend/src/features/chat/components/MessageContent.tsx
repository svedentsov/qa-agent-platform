import React, { FC, useMemo } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { Message } from '../../../types';
import { CodeBlock } from './CodeBlock';
import { MessageEditor } from './MessageEditor';
import { TextHighlighter } from '../../../components/TextHighlighter';
import styles from './ChatMessage.module.css';

/**
 * @interface MessageContentProps
 * @description Пропсы для компонента, отображающего содержимое сообщения.
 */
interface MessageContentProps {
  message: Message;
  isEditing: boolean;
  highlightTerm: string;
  onSave: (newContent: string) => void;
  onCancel: () => void;
}

/**
 * @description Внутренний компонент для рендеринга инлайн-кода с поддержкой подсветки.
 */
const InlineCode: FC<{ children: React.ReactNode, highlightTerm: string }> = ({ children, highlightTerm }) => {
    return (
        <code className={styles.inlineCode}>
            <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
        </code>
    );
};

/**
 * Функция для очистки контента от RAG-обертки (JSON), если она присутствует.
 * Поддерживает как полный JSON, так и потоковый (частичный).
 */
const cleanRagContent = (text: string): string => {
    if (!text) return '';
    const trimmed = text.trim();

    // Эвристика 1: Полный валидный JSON
    if ((trimmed.startsWith('{') || trimmed.startsWith('```json')) && (trimmed.includes('"finalAnswer"'))) {
        try {
            // Пытаемся извлечь JSON блок, если он в markdown
            let jsonString = trimmed;
            const matchMarkdown = /```json\s*([\s\S]*?)\s*```/.exec(trimmed);
            if (matchMarkdown) {
                jsonString = matchMarkdown[1];
            }

            const parsed = JSON.parse(jsonString);
            if (parsed.finalAnswer) {
                return parsed.finalAnswer;
            }
        } catch (e) {
            // Игнорируем ошибки парсинга, идем к эвристике 2
        }
    }

    // Эвристика 2: Потоковый/невалидный JSON (RegEx)
    // Ищем контент поля finalAnswer.
    // Поддерживает многострочный текст и экранированные кавычки.
    const match = /"finalAnswer"\s*:\s*"(.*?)(?:"\s*}|$)/s.exec(text);

    if (match && match[1]) {
        let content = match[1];

        // Ручная обработка экранированных символов JSON
        return content
            .replace(/\\n/g, '\n')
            .replace(/\\r/g, '')
            .replace(/\\"/g, '"')
            .replace(/\\\\/g, '\\')
            .replace(/\\t/g, '\t');
    }

    // Если это просто JSON, но мы не смогли извлечь finalAnswer, возможно, он еще пишется.
    // В этом случае лучше пока ничего не показывать или показать "Генерация ответа...",
    // чем показывать сырой JSON.
    if (trimmed.startsWith('{"extractedFacts":') && !trimmed.includes('"finalAnswer":')) {
         return "...анализ фактов...";
    }

    // Если не похоже на JSON-структуру RAG, возвращаем как есть
    return text;
};


/**
 * Презентационный компонент, отвечающий за рендеринг содержимого сообщения.
 * Включает логику очистки RAG-ответов от JSON-обертки.
 * @param {MessageContentProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const MessageContent: FC<MessageContentProps> = ({ message, isEditing, highlightTerm, onSave, onCancel }) => {
  const isUser = message.type === 'user';

  // Вычисляем текст для отображения. Для ассистента пытаемся извлечь суть из JSON.
  const displayContent = useMemo(() => {
      return isUser ? message.text : cleanRagContent(message.text);
  }, [message.text, isUser]);

  const markdownComponents = useMemo(() => ({
      p: ({ children }: { children?: React.ReactNode }) => (
        <p><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></p>
      ),
      li: ({ children }: { children?: React.ReactNode }) => (
        <li><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></li>
      ),
      h1: ({ children }: { children?: React.ReactNode }) => <h1><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h1>,
      h2: ({ children }: { children?: React.ReactNode }) => <h2><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h2>,
      h3: ({ children }: { children?: React.ReactNode }) => <h3><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h3>,
      code: ({ node, className, children, ...props }: any) => {
        const match = /language-(\w+)/.exec(className || '');
        return match
            ? <CodeBlock language={match[1]} highlightTerm={highlightTerm}>{String(children).replace(/\n$/, '')}</CodeBlock>
            : <InlineCode highlightTerm={highlightTerm}>{children}</InlineCode>;
      },
      table: ({ node, ...props }: any) => <table className={styles.markdownTable} {...props} />,
  }), [highlightTerm]);

  if (isEditing) {
    // При редактировании показываем исходный (сырой) текст, чтобы не потерять данные
    return <MessageEditor initialText={message.text} onSave={onSave} onCancel={onCancel} />;
  }

  const contentBubbleClass = isUser ? styles.userBubble : styles.assistantBubble;
  const errorClass = message.error ? styles.isError : '';

  return (
      <div className={`${styles.bubble} ${contentBubbleClass} ${errorClass}`}>
        <ReactMarkdown remarkPlugins={[remarkGfm]} components={markdownComponents}>
          {displayContent || (message.error ? `**Ошибка:** ${message.error}` : '')}
        </ReactMarkdown>
      </div>
  );
};
