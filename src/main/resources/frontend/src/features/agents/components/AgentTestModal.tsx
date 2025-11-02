import React, { FC, useState, useRef } from 'react';
import { useMutation } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../../api';
import { AgentDefinition, AgentResult } from '../../../types';
import { Modal } from '../../../components/Modal';
import { CodeBlock } from '../../chat/components/CodeBlock';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './AgentTestModal.module.css';

interface AgentTestModalProps {
  isOpen: boolean;
  onClose: () => void;
  agent: AgentDefinition | null;
}

/**
 * Проверяет, является ли значение объектом с полями fileName и content.
 */
const isGeneratedFile = (value: any): value is { fileName: string; content: string } => {
    return value && typeof value === 'object' && 'fileName' in value && 'content' in value;
}

/**
 * Рендерит результаты работы агента, распознавая сгенерированный код.
 */
const ResultRenderer: FC<{ result: AgentResult | { error: string } }> = ({ result }) => {
    if ('error' in result) {
        return <CodeBlock language="text">{result.error}</CodeBlock>;
    }

    const { details } = result;
    const generatedFile = details?.generatedTestFile || details?.codePatch;
    const generatedFilesMap = details?.generated_files;

    if (isGeneratedFile(generatedFile)) {
        return <CodeBlock language="java" filePath={generatedFile.fileName}>{generatedFile.content}</CodeBlock>;
    }

    if (generatedFilesMap && typeof generatedFilesMap === 'object') {
        return (
            <>
                {Object.entries(generatedFilesMap).map(([fileName, content]) => (
                    <CodeBlock key={fileName} language={fileName.split('.').pop() || 'text'} filePath={fileName}>
                        {content as string}
                    </CodeBlock>
                ))}
            </>
        );
    }

    return <CodeBlock language="json">{JSON.stringify(result, null, 2)}</CodeBlock>;
}


/**
 * Модальное окно для интерактивного тестирования одного агента.
 * @param {AgentTestModalProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const AgentTestModal: FC<AgentTestModalProps> = ({ isOpen, onClose, agent }) => {
  const [args, setArgs] = useState('{}');
  const [result, setResult] = useState<AgentResult | { error: string } | null>(null);

  const agentClassRef = useRef<HTMLElement>(null);
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  const submitButtonRef = useRef<HTMLButtonElement>(null);
  useSuperellipse(agentClassRef);
  useSuperellipse(textareaRef);
  useSuperellipse(submitButtonRef);


  const testMutation = useMutation<AgentResult, Error, { agentName: string; args: Record<string, any> }>({
    mutationFn: (variables) => api.testAgent(variables.agentName, variables.args),
    onSuccess: (data) => {
      setResult(data);
      toast.success(`Агент ${agent?.name} успешно выполнен.`);
    },
    onError: (error: Error) => {
      setResult({ error: error.message });
      toast.error(`Ошибка выполнения: ${error.message}`);
    },
  });

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!agent) return;
    try {
      const parsedArgs = JSON.parse(args);
      setResult(null);
      testMutation.mutate({ agentName: agent.name, args: parsedArgs });
    } catch (error) {
      toast.error('Невалидный JSON в аргументах.');
    }
  };

  if (!agent) return null;

  return (
    <Modal isOpen={isOpen} onClose={onClose} title={`Тестирование агента: ${agent.name}`}>
      <div className={styles.agentInfo}>
        <p className={styles.agentDescription}>{agent.description}</p>
        <code ref={agentClassRef} className={`${styles.agentClass} ${containerStyles.container}`}>{agent.implementationClass}</code>
      </div>
      <form onSubmit={handleSubmit} className={styles.form}>
        <div className={styles.formGroup}>
          <label htmlFor="agent-args" className={styles.label}>Аргументы (JSON):</label>
          <textarea
            id="agent-args"
            ref={textareaRef}
            value={args}
            onChange={(e) => setArgs(e.target.value)}
            className={`${styles.textarea} ${containerStyles.container}`}
            rows={5}
            placeholder='{ "key": "value" }'
          />
        </div>
        <button ref={submitButtonRef} type="submit" disabled={testMutation.isPending} className={`${styles.submitButton} ${containerStyles.container}`}>
          {testMutation.isPending ? 'Выполнение...' : 'Запустить'}
        </button>
      </form>
      {(result || testMutation.isPending) && (
        <div className={styles.resultContainer}>
            {testMutation.isPending && <p>Ожидание результата...</p>}
            {result && <ResultRenderer result={result} />}
        </div>
      )}
    </Modal>
  );
};
