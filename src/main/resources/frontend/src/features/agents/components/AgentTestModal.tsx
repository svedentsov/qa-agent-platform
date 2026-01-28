import React, { FC, useState, useEffect } from 'react';
import { useMutation } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../../api';
import { AgentDefinition, AgentResult } from '../../../types';
import { Modal } from '../../../components/Modal';
import { CodeBlock } from '../../chat/components/CodeBlock';
import styles from './AgentTestModal.module.css';

interface AgentTestModalProps {
  isOpen: boolean;
  onClose: () => void;
  agent: AgentDefinition | null;
}

interface GeneratedFileContent {
    fileName: string;
    content: string;
}

const isGeneratedFile = (value: unknown): value is GeneratedFileContent => {
    return (
        typeof value === 'object' &&
        value !== null &&
        'fileName' in value &&
        'content' in value &&
        typeof (value as GeneratedFileContent).fileName === 'string' &&
        typeof (value as GeneratedFileContent).content === 'string'
    );
};

/**
 * Компонент для отображения результатов выполнения агента.
 * Автоматически определяет формат (код, файлы или JSON) и выбирает способ отображения.
 */
const ResultRenderer: FC<{ result: AgentResult | { error: string } }> = ({ result }) => {
    if ('error' in result) {
        return <div className={styles.errorResult}>Ошибка: {result.error}</div>;
    }

    const { details } = result;

    // Эвристики для определения типа контента
    const generatedTestFile = details?.generatedTestFile;
    const codePatch = details?.codePatch;
    const generatedFilesMap = details?.generated_files;

    // 1. Одиночный сгенерированный файл (например, TestGenerator)
    if (isGeneratedFile(generatedTestFile)) {
        return <CodeBlock language="java" filePath={generatedTestFile.fileName}>{generatedTestFile.content}</CodeBlock>;
    }

    // 2. Патч кода (например, Refactoring)
    if (isGeneratedFile(codePatch)) {
         // codePatch может быть объектом CodePatch, который имеет другую структуру,
         // но здесь мы предполагаем унификацию. Если CodePatch это record,
         // то лучше вывести его JSON или адаптировать.
         // Для простоты выводим JSON, если структура не совпадает с GeneratedFileContent
         return <CodeBlock language="json">{JSON.stringify(codePatch, null, 2)}</CodeBlock>;
    }

    // 3. Множество файлов (например, Scaffolding)
    if (generatedFilesMap && typeof generatedFilesMap === 'object') {
        return (
            <div className={styles.multiFileResult}>
                {Object.entries(generatedFilesMap).map(([fileName, content]) => (
                    <div key={fileName} className={styles.fileItem}>
                        <CodeBlock
                            language={fileName.split('.').pop() || 'text'}
                            filePath={fileName}
                        >
                            {String(content)}
                        </CodeBlock>
                    </div>
                ))}
            </div>
        );
    }

    // 4. Fallback: JSON представление результата
    return <CodeBlock language="json">{JSON.stringify(result, null, 2)}</CodeBlock>;
};


export const AgentTestModal: FC<AgentTestModalProps> = ({ isOpen, onClose, agent }) => {
  const [args, setArgs] = useState('{}');
  const [result, setResult] = useState<AgentResult | { error: string } | null>(null);

  useEffect(() => {
      if (isOpen) {
          setArgs('{}');
          setResult(null);
      }
  }, [isOpen, agent?.name]);

  const testMutation = useMutation<AgentResult, Error, { agentName: string; args: Record<string, any> }>({
    mutationFn: (variables) => api.testAgent(variables.agentName, variables.args),
    onSuccess: (data) => {
      setResult(data);
      toast.success(`Агент ${agent?.name} выполнен успешно`);
    },
    onError: (error: Error) => {
      setResult({ error: error.message });
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!agent) return;

    let parsedArgs: Record<string, any>;
    try {
      parsedArgs = JSON.parse(args);
    } catch (error) {
      toast.error('Ошибка в JSON аргументов. Проверьте синтаксис.');
      return;
    }

    setResult(null);
    testMutation.mutate({ agentName: agent.name, args: parsedArgs });
  };

  if (!agent) return null;

  return (
    <Modal
        isOpen={isOpen}
        onClose={onClose}
        title={`Тестирование: ${agent.name}`}
        maxWidth="800px"
    >
      <div className={styles.agentInfo}>
        <p className={styles.agentDescription}>{agent.description}</p>
        <code className={styles.agentClass}>{agent.implementationClass}</code>
      </div>

      <form onSubmit={handleSubmit} className={styles.form}>
        <div className={styles.formGroup}>
          <label htmlFor="agent-args" className={styles.label}>
            Аргументы (JSON)
          </label>
          <textarea
            id="agent-args"
            value={args}
            onChange={(e) => setArgs(e.target.value)}
            className={`${styles.textarea} customScrollbar`}
            rows={5}
            placeholder='{ "key": "value" }'
            spellCheck={false}
          />
        </div>

        <button
            type="submit"
            disabled={testMutation.isPending}
            className={styles.submitButton}
        >
          {testMutation.isPending ? 'Выполнение...' : 'Запустить'}
        </button>
      </form>

      {(result || testMutation.isPending) && (
        <div className={styles.resultContainer} aria-live="polite">
            {testMutation.isPending && <p className={styles.loadingText}>Агент работает...</p>}
            {result && <ResultRenderer result={result} />}
        </div>
      )}
    </Modal>
  );
};
