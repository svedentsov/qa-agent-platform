import React, { FC, useState, useEffect } from 'react';
import { useMutation } from '@tanstack/react-query';
import { Button, Field, Modal, PageState, Textarea, platformToast } from '../../../components';
import { api } from '../../../api';
import type { AgentRuntimeJsonObject } from '../../../types';
import type { AgentDefinition, AgentResult } from '../types';
import { CodeBlock } from '../../chat/components/CodeBlock';
import { agentRunArgumentsErrorMessage, parseAgentRunArguments } from '../agentRunArguments';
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

const ResultRenderer: FC<{ result: AgentResult | { error: string } }> = ({ result }) => {
    if ('error' in result) {
        return <div className={styles.errorResult}>Ошибка: {result.error}</div>;
    }

    const { details } = result;

    const generatedTestFile = details?.generatedTestFile;
    const codePatch = details?.codePatch;
    const generatedFilesMap = details?.generated_files;

    if (isGeneratedFile(generatedTestFile)) {
        return <CodeBlock language="java" filePath={generatedTestFile.fileName}>{generatedTestFile.content}</CodeBlock>;
    }

    if (isGeneratedFile(codePatch)) {
         return <CodeBlock language="json">{JSON.stringify(codePatch, null, 2)}</CodeBlock>;
    }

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

  const testMutation = useMutation<AgentResult, Error, { agentName: string; args: AgentRuntimeJsonObject }>({
    mutationFn: (variables) => api.testAgent(variables.agentName, variables.args),
    onSuccess: (data) => {
      setResult(data);
      platformToast.success(`Агент ${agent?.name} выполнен успешно`);
    },
    onError: (error: Error) => {
      setResult({ error: error.message });
      platformToast.error(`Ошибка: ${error.message}`);
    },
  });

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!agent) return;

    let parsedArgs: AgentRuntimeJsonObject;
    try {
      parsedArgs = parseAgentRunArguments(args);
    } catch (error) {
      platformToast.error(agentRunArgumentsErrorMessage(error));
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
        beforeClose={() => !testMutation.isPending}
        title={`Тестирование: ${agent.name}`}
        maxWidth="800px"
        footer={(
          <>
            <Button variant="secondary" onClick={onClose} disabled={testMutation.isPending}>Закрыть</Button>
            <Button variant="primary" type="submit" form="agent-test-form" loading={testMutation.isPending}>
              {testMutation.isPending ? 'Выполняем…' : 'Запустить'}
            </Button>
          </>
        )}
    >
      <div className={styles.agentInfo}>
        <p className={styles.agentDescription}>{agent.description}</p>
        <code className={styles.agentClass}>{agent.implementationClass}</code>
      </div>

      <form id="agent-test-form" onSubmit={handleSubmit} className={styles.form}>
        <Field label="Аргументы (JSON)">
          <Textarea
            id="agent-args"
            value={args}
            onChange={(e) => setArgs(e.target.value)}
            className={`${styles.textarea} customScrollbar`}
            placeholder='{ "key": "value" }'
            spellCheck={false}
          />
        </Field>
      </form>

      {(result || testMutation.isPending) && (
        <div className={styles.resultContainer} aria-live="polite">
            {testMutation.isPending && <PageState kind="loading" variant="compact" title="Агент работает…" />}
            {result && <ResultRenderer result={result} />}
        </div>
      )}
    </Modal>
  );
};
