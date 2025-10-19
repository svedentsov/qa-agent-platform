import React, { FC, useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../../api';
import { AgentDefinition } from '../../../types';
import { Modal } from '../../../components/Modal';
import { CodeBlock } from '../../chat/components/CodeBlock';
import styles from './AgentTestModal.module.css';

/**
 * @interface AgentTestModalProps
 * @description Пропсы для модального окна тестирования агента.
 */
interface AgentTestModalProps {
  isOpen: boolean;
  onClose: () => void;
  agent: AgentDefinition | null;
}

/**
 * Модальное окно для интерактивного тестирования одного агента.
 * @param {AgentTestModalProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const AgentTestModal: FC<AgentTestModalProps> = ({ isOpen, onClose, agent }) => {
  const [args, setArgs] = useState('{}');
  const [result, setResult] = useState<any | null>(null);

  const testMutation = useMutation({
    mutationFn: (variables: { agentName: string; args: Record<string, any> }) =>
      api.testAgent(variables.agentName, variables.args),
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
        <code className={styles.agentClass}>{agent.implementationClass}</code>
      </div>
      <form onSubmit={handleSubmit} className={styles.form}>
        <div className={styles.formGroup}>
          <label htmlFor="agent-args" className={styles.label}>Аргументы (JSON):</label>
          <textarea
            id="agent-args"
            value={args}
            onChange={(e) => setArgs(e.target.value)}
            className={styles.textarea}
            rows={5}
            placeholder='{ "key": "value" }'
          />
        </div>
        <button type="submit" disabled={testMutation.isPending} className={styles.submitButton}>
          {testMutation.isPending ? 'Выполнение...' : 'Запустить'}
        </button>
      </form>
      {(result || testMutation.isPending) && (
        <div className={styles.resultContainer}>
            {testMutation.isPending && <p>Ожидание результата...</p>}
            {result && <CodeBlock language="json">{JSON.stringify(result, null, 2)}</CodeBlock>}
        </div>
      )}
    </Modal>
  );
};
