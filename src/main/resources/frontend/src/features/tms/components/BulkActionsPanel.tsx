import React, { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import {
  X, CheckCircle, AlertTriangle, Loader2,
  Trash2, Archive, RefreshCw, Tag, Flag, Type, Copy
} from 'lucide-react';
import {
  BulkOperationType,
  BulkOperationTypeType,
  BulkOperationTypeLabels,
  BulkOperationStatus,
  BulkOperationRequest
} from '../types';
import * as api from '../api/testCaseExtendedApi';
import { Heading } from '../../../components/elements';
import styles from './BulkActionsPanel.module.css';

interface BulkActionsPanelProps {
  projectId: string;
  selectedIds: string[];
  onClose: () => void;
  onComplete: () => void;
}

export const BulkActionsPanel: React.FC<BulkActionsPanelProps> = ({
  projectId,
  selectedIds,
  onClose,
  onComplete
}) => {
  const queryClient = useQueryClient();
  const [selectedOperation, setSelectedOperation] = useState<BulkOperationTypeType | null>(null);
  const [configValue, setConfigValue] = useState<string>('');

  const bulkMutation = useMutation({
    mutationFn: (request: BulkOperationRequest) => api.executeBulkOperation(projectId, request),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      onComplete();
    }
  });

  const operations = [
    { type: BulkOperationType.STATUS_CHANGE, icon: RefreshCw, color: '#17a2b8' },
    { type: BulkOperationType.PRIORITY_CHANGE, icon: Flag, color: '#fd7e14' },
    { type: BulkOperationType.TYPE_CHANGE, icon: Type, color: '#6c757d' },
    { type: BulkOperationType.TAG_ADD, icon: Tag, color: '#28a745' },
    { type: BulkOperationType.ARCHIVE, icon: Archive, color: '#ffc107' },
    { type: BulkOperationType.DELETE, icon: Trash2, color: '#dc3545' },
    { type: BulkOperationType.CLONE, icon: Copy, color: '#6f42c1' },
  ];

  const handleExecute = () => {
    if (!selectedOperation) return;

    let config: Record<string, unknown> = {};

    switch (selectedOperation) {
      case BulkOperationType.STATUS_CHANGE:
        config = { status: configValue };
        break;
      case BulkOperationType.PRIORITY_CHANGE:
        config = { priority: configValue };
        break;
      case BulkOperationType.TYPE_CHANGE:
        config = { type: configValue };
        break;
      case BulkOperationType.TAG_ADD:
        config = { tags: configValue.split(',').map(t => t.trim()) };
        break;
      default:
        break;
    }

    bulkMutation.mutate({
      operationType: selectedOperation,
      targetIds: selectedIds,
      operationConfig: config
    });
  };

  const configurableOperations: BulkOperationTypeType[] = [
    BulkOperationType.STATUS_CHANGE,
    BulkOperationType.PRIORITY_CHANGE,
    BulkOperationType.TYPE_CHANGE,
    BulkOperationType.TAG_ADD
  ];
  const needsConfig = selectedOperation ? configurableOperations.includes(selectedOperation) : false;

  const renderConfigInput = () => {
    if (!selectedOperation || !needsConfig) return null;

    switch (selectedOperation) {
      case BulkOperationType.STATUS_CHANGE:
        return (
          <select
            value={configValue}
            onChange={(e) => setConfigValue(e.target.value)}
            className={styles.select}
          >
            <option value="">Выберите статус</option>
            <option value="DRAFT">Черновик</option>
            <option value="ACTIVE">Активен</option>
            <option value="ARCHIVED">Архивирован</option>
            <option value="PENDING_APPROVAL">На ревью</option>
          </select>
        );
      case BulkOperationType.PRIORITY_CHANGE:
        return (
          <select
            value={configValue}
            onChange={(e) => setConfigValue(e.target.value)}
            className={styles.select}
          >
            <option value="">Выберите приоритет</option>
            <option value="HIGH">Высокий</option>
            <option value="MEDIUM">Средний</option>
            <option value="LOW">Низкий</option>
          </select>
        );
      case BulkOperationType.TYPE_CHANGE:
        return (
          <select
            value={configValue}
            onChange={(e) => setConfigValue(e.target.value)}
            className={styles.select}
          >
            <option value="">Выберите тип</option>
            <option value="POSITIVE">Позитивный</option>
            <option value="NEGATIVE">Негативный</option>
            <option value="EDGE_CASE">Граничный</option>
          </select>
        );
      case BulkOperationType.TAG_ADD:
        return (
          <input
            type="text"
            value={configValue}
            onChange={(e) => setConfigValue(e.target.value)}
            placeholder="Введите теги через запятую"
            className={styles.input}
          />
        );
      default:
        return null;
    }
  };

  const isExecuting = bulkMutation.isPending;
  const result = bulkMutation.data;

  return (
    <div className={styles.panel}>
      <div className={styles.header}>
        <Heading level={3} className={styles.title}>
          Массовые операции
          <span className={styles.count}>{selectedIds.length} выбрано</span>
        </Heading>
        <button onClick={onClose} className={styles.closeButton}>
          <X size={20} />
        </button>
      </div>

      {result ? (
        <div className={styles.result}>
          {result.status === BulkOperationStatus.COMPLETED ? (
            <>
              <CheckCircle size={48} className={styles.successIcon} />
              <Heading level={4}>Операция завершена</Heading>
              <p>Успешно обработано: {result.successCount}</p>
              {result.errorCount > 0 && (
                <p className={styles.errorText}>Ошибок: {result.errorCount}</p>
              )}
            </>
          ) : result.status === BulkOperationStatus.FAILED ? (
            <>
              <AlertTriangle size={48} className={styles.errorIcon} />
              <Heading level={4}>Операция не удалась</Heading>
            </>
          ) : (
            <>
              <Loader2 size={48} className={styles.spinner} />
              <Heading level={4}>Выполняется...</Heading>
              <p>{result.processedCount} / {result.totalCount}</p>
            </>
          )}
          <button onClick={onClose} className={styles.button}>
            Закрыть
          </button>
        </div>
      ) : (
        <>
          <div className={styles.operations}>
            {operations.map(({ type, icon: Icon, color }) => (
              <button
                key={type}
                className={`${styles.operationButton} ${selectedOperation === type ? styles.selected : ''}`}
                onClick={() => setSelectedOperation(type)}
                disabled={isExecuting}
              >
                <Icon size={20} style={{ color }} />
                <span>{BulkOperationTypeLabels[type]}</span>
              </button>
            ))}
          </div>

          {selectedOperation && needsConfig && (
            <div className={styles.configSection}>
              <label className={styles.label}>
                {BulkOperationTypeLabels[selectedOperation]}
              </label>
              {renderConfigInput()}
            </div>
          )}

          <div className={styles.actions}>
            <button
              onClick={handleExecute}
              className={styles.executeButton}
              disabled={!selectedOperation || (needsConfig && !configValue) || isExecuting}
            >
              {isExecuting ? (
                <>
                  <Loader2 size={16} className={styles.spinner} />
                  Выполняется...
                </>
              ) : (
                'Выполнить'
              )}
            </button>
            <button onClick={onClose} className={styles.cancelButton}>
              Отмена
            </button>
          </div>
        </>
      )}
    </div>
  );
};
