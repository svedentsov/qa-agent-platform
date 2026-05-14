import React, { useState } from 'react';
import toast from 'react-hot-toast';
import { AlertTriangle, CheckCircle2, Play, Power, RefreshCw, Search, XCircle } from 'lucide-react';
import {
    JobStatus,
    ScheduleMappingDetail,
    ScheduleMappingLevel,
    ScheduleMappingRow,
    ScheduleTargetType,
    ScheduleValidationStatus,
} from '../types/schedule.types';
import {
    useScheduleMappingActions,
    useScheduleMappingDetail,
    useScheduleMappings,
} from '../hooks/useScheduleJobs';
import styles from '../pages/SchedulePage.module.css';

const statusLabels: Record<JobStatus, string> = {
    PENDING: 'Ожидание',
    RUNNING: 'Выполняется',
    COMPLETED: 'Успешно',
    WARNING: 'Предупреждение',
    FAILED: 'Ошибка',
    CANCELLED: 'Отменено',
};

const validationLabels: Record<ScheduleValidationStatus, string> = {
    UNKNOWN: 'Не проверено',
    SUCCESS: 'Успешно',
    WARNING: 'Предупреждение',
    ERROR: 'Ошибка',
};

const targetTypeLabels: Record<ScheduleTargetType, string> = {
    AGENT: 'Агент',
    PIPELINE: 'Пайплайн',
    TMS: 'TMS',
    KNOWLEDGE: 'База знаний',
    MAINTENANCE: 'Обслуживание',
    INTEGRATION: 'Интеграция',
};

const levelLabels: Record<ScheduleMappingLevel, string> = {
    INFO: 'Информация',
    WARN: 'Предупреждение',
    ERROR: 'Ошибка',
};

export const ScheduleMappingView: React.FC = () => {
    const [query, setQuery] = useState('');
    const [targetType, setTargetType] = useState<ScheduleTargetType | ''>('');
    const [level, setLevel] = useState<ScheduleMappingLevel | ''>('');
    const [status, setStatus] = useState<JobStatus | ''>('');
    const [validationStatus, setValidationStatus] = useState<ScheduleValidationStatus | ''>('');
    const [selectedJobId, setSelectedJobId] = useState<number | null>(null);

    const { data: mappings = [], isLoading, isError } = useScheduleMappings({
        query: query || undefined,
        targetType: targetType || undefined,
        level: level || undefined,
        status: status || undefined,
        validationStatus: validationStatus || undefined,
        page: 0,
        size: 100,
        sort: 'jobName,asc',
    });
    const effectiveSelectedJobId = selectedJobId ?? mappings[0]?.jobId ?? null;
    const { data: detail } = useScheduleMappingDetail(effectiveSelectedJobId);
    const actions = useScheduleMappingActions();

    const selected = detail?.mapping ?? mappings.find(item => item.jobId === effectiveSelectedJobId) ?? null;

    const runAction = (kind: 'validate' | 'toggle' | 'execute', mapping: ScheduleMappingRow) => {
        const options = {
            onSuccess: () => toast.success(actionSuccess(kind)),
            onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
        };
        if (kind === 'validate') {
            actions.validateMutation.mutate(mapping.jobId, options);
        } else if (kind === 'toggle') {
            actions.toggleMutation.mutate({ jobId: mapping.jobId, enabled: mapping.enabled }, options);
        } else {
            actions.executeMutation.mutate(mapping.jobId, options);
        }
    };

    if (isLoading) {
        return (
            <div className={styles.loadingState}>
                <RefreshCw className={styles.spinner} size={32} />
                <span>Загрузка сопоставлений...</span>
            </div>
        );
    }

    if (isError) {
        return (
            <div className={styles.emptyState}>
                <AlertTriangle className={styles.emptyIcon} size={42} />
                <span className={styles.emptyTitle}>Сопоставления недоступны</span>
                <span className={styles.emptyText}>Проверьте серверный API расписаний.</span>
            </div>
        );
    }

    return (
        <div className={styles.mappingWorkspace}>
            <section className={styles.mappingMain}>
                <div className={styles.toolbar}>
                    <label className={styles.searchInput}>
                        <Search size={16} />
                        <input
                            value={query}
                            onChange={(event) => setQuery(event.target.value)}
                            placeholder="Поиск по задаче, обработчику, агенту..."
                        />
                    </label>
                    <select aria-label="Тип цели" className={styles.filterSelect} value={targetType} onChange={(event) => setTargetType(event.target.value as ScheduleTargetType | '')}>
                        <option value="">Все цели</option>
                        <option value="AGENT">Агент</option>
                        <option value="PIPELINE">Пайплайн</option>
                    </select>
                    <select aria-label="Уровень" className={styles.filterSelect} value={level} onChange={(event) => setLevel(event.target.value as ScheduleMappingLevel | '')}>
                        <option value="">Все уровни</option>
                        <option value="INFO">Информация</option>
                        <option value="WARN">Предупреждение</option>
                        <option value="ERROR">Ошибка</option>
                    </select>
                    <select aria-label="Статус сопоставления" className={styles.filterSelect} value={status} onChange={(event) => setStatus(event.target.value as JobStatus | '')}>
                        <option value="">Все статусы</option>
                        <option value="PENDING">Ожидание</option>
                        <option value="RUNNING">Выполняется</option>
                        <option value="COMPLETED">Успешно</option>
                        <option value="WARNING">Предупреждение</option>
                        <option value="FAILED">Ошибка</option>
                        <option value="CANCELLED">Отменено</option>
                    </select>
                    <select aria-label="Статус валидации" className={styles.filterSelect} value={validationStatus} onChange={(event) => setValidationStatus(event.target.value as ScheduleValidationStatus | '')}>
                        <option value="">Любая валидация</option>
                        <option value="SUCCESS">Успешно</option>
                        <option value="WARNING">Предупреждение</option>
                        <option value="ERROR">Ошибка</option>
                        <option value="UNKNOWN">Не проверено</option>
                    </select>
                </div>

                <table className={`${styles.table} ${styles.mappingTable}`}>
                    <thead>
                        <tr>
                            <th>Задача</th>
                            <th>Класс обработчика</th>
                            <th>Цель</th>
                            <th>Уровень</th>
                            <th>Схема параметров</th>
                            <th>Обязательные входы</th>
                            <th>Последняя проверка</th>
                            <th>Владелец</th>
                            <th>Статус</th>
                            <th />
                        </tr>
                    </thead>
                    <tbody>
                        {mappings.map(mapping => (
                            <tr
                                key={mapping.jobId}
                                className={mapping.jobId === effectiveSelectedJobId ? styles.selected : ''}
                                onClick={() => setSelectedJobId(mapping.jobId)}
                            >
                                <td>
                                    <div className={styles.jobName}>{mapping.jobName}</div>
                                    {mapping.description && <div className={styles.jobDescription}>{mapping.description}</div>}
                                </td>
                                <td>{shortClassName(mapping.handlerClass)}</td>
                                <td>
                                    <div className={styles.jobName}>{targetTypeLabel(mapping.targetType)}</div>
                                    <div className={styles.jobDescription}>{mapping.targetDisplayName ?? mapping.targetName ?? '-'}</div>
                                </td>
                                <td>{levelBadge(mapping.level)}</td>
                                <td>{mapping.parameterSchemaId ?? '-'}</td>
                                <td>{mapping.requiredInputsCount}</td>
                                <td>{validationBadge(mapping.lastValidationStatus ?? 'UNKNOWN')}</td>
                                <td>{mapping.owner ?? '-'}</td>
                                <td>{statusBadge(mapping.status, mapping.enabled)}</td>
                                <td>
                                    <div className={styles.actionButtons}>
                                        <button className={styles.iconButton} title="Валидировать" onClick={(event) => { event.stopPropagation(); runAction('validate', mapping); }}>
                                            <CheckCircle2 size={15} />
                                        </button>
                                        <button className={styles.iconButton} title="Запустить" onClick={(event) => { event.stopPropagation(); runAction('execute', mapping); }}>
                                            <Play size={15} />
                                        </button>
                                    </div>
                                </td>
                            </tr>
                        ))}
                    </tbody>
                </table>
            </section>

            <MappingPanel
                detail={detail}
                selected={selected}
                actionPending={actions.validateMutation.isPending || actions.toggleMutation.isPending || actions.executeMutation.isPending}
                onAction={runAction}
            />
        </div>
    );
};

const MappingPanel: React.FC<{
    detail: ScheduleMappingDetail | null | undefined;
    selected: ScheduleMappingRow | null;
    actionPending: boolean;
    onAction: (kind: 'validate' | 'toggle' | 'execute', mapping: ScheduleMappingRow) => void;
}> = ({ detail, selected, actionPending, onAction }) => {
    if (!selected) {
        return (
            <aside className={styles.mappingPanel}>
                <div className={styles.emptyState}>
                    <span className={styles.emptyTitle}>Нет сопоставлений</span>
                    <span className={styles.emptyText}>Создайте расписание с типом и именем цели.</span>
                </div>
            </aside>
        );
    }

    return (
        <aside className={styles.mappingPanel}>
            <div className={styles.panelHeader}>
                <div>
                    <h3 className={styles.panelTitle}>{selected.jobName}</h3>
                    <span className={`${styles.badge} ${styles[(selected.lastValidationStatus ?? 'UNKNOWN').toLowerCase()] ?? ''}`}>
                        {validationLabels[selected.lastValidationStatus ?? 'UNKNOWN']}
                    </span>
                </div>
                <div className={styles.actionButtons}>
                    <button className={styles.iconButton} disabled={actionPending} title="Валидировать" onClick={() => onAction('validate', selected)}>
                        <CheckCircle2 size={16} />
                    </button>
                    <button className={styles.iconButton} disabled={actionPending} title="Запустить сейчас" onClick={() => onAction('execute', selected)}>
                        <Play size={16} />
                    </button>
                    <button className={styles.iconButton} disabled={actionPending} title={selected.enabled ? 'Отключить' : 'Включить'} onClick={() => onAction('toggle', selected)}>
                        <Power size={16} />
                    </button>
                </div>
            </div>

            <div className={styles.panelContent}>
                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Контракт обработчика</h4>
                    <div className={styles.infoGrid}>
                        <InfoRow label="Класс обработчика" value={selected.handlerClass} />
                        <InfoRow label="Тип цели" value={targetTypeLabel(selected.targetType)} />
                        <InfoRow label="Имя цели" value={selected.targetName ?? '-'} />
                        <InfoRow label="Уровень" value={levelLabel(selected.level)} />
                        <InfoRow label="Владелец" value={selected.owner ?? '-'} />
                        <InfoRow label="Схема параметров" value={selected.parameterSchemaId ?? detail?.handlerContract?.schemaId ?? '-'} />
                    </div>
                </section>

                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Обязательные входные данные</h4>
                    {detail?.requiredInputs.length ? (
                        <div className={styles.mappingPills}>
                            {detail.requiredInputs.map(input => (
                                <span key={input} className={styles.mappingPill}>{input}</span>
                            ))}
                        </div>
                    ) : (
                        <p className={styles.emptyText}>Нет обязательных параметров</p>
                    )}
                    {!!detail?.missingInputs.length && (
                        <div className={styles.mappingWarning}>
                            <XCircle size={15} />
                            Не заполнено: {detail.missingInputs.join(', ')}
                        </div>
                    )}
                </section>

                <CodeSection title="JSON-схема" value={detail?.jsonSchema} />
                <CodeSection title="Пример полезной нагрузки" value={detail?.samplePayload} />

                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Результат валидации</h4>
                    <div className={styles.infoGrid}>
                        <InfoRow label="Статус" value={validationLabels[selected.lastValidationStatus ?? 'UNKNOWN']} />
                        <InfoRow label="Время" value={formatDate(selected.lastValidationAt)} />
                        <InfoRow label="Сообщение" value={selected.lastValidationMessage ?? '-'} />
                    </div>
                </section>

                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Связанные расписания</h4>
                    {detail?.relatedSchedules.length ? detail.relatedSchedules.map(schedule => (
                        <div key={schedule.jobId} className={styles.executionItem}>
                            <span>{schedule.jobName}</span>
                            <span>{schedule.enabled ? 'Активно' : 'Неактивно'}</span>
                        </div>
                    )) : <p className={styles.emptyText}>Нет связанных расписаний</p>}
                </section>

                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Последние выполнения</h4>
                    {detail?.recentExecutions.length ? detail.recentExecutions.map(execution => (
                        <div key={execution.executionId} className={styles.executionItem}>
                            <span>{formatDate(execution.startedAt)}</span>
                            <span>{statusLabels[execution.status] ?? execution.status}</span>
                        </div>
                    )) : <p className={styles.emptyText}>Запусков пока нет</p>}
                </section>
            </div>
        </aside>
    );
};

const InfoRow: React.FC<{ label: string; value: string }> = ({ label, value }) => (
    <div className={styles.infoRow}>
        <span className={styles.infoLabel}>{label}</span>
        <span className={styles.infoValue} title={value}>{value}</span>
    </div>
);

const CodeSection: React.FC<{ title: string; value?: string | null }> = ({ title, value }) => {
    if (!value) return null;
    return (
        <section className={styles.panelSection}>
            <h4 className={styles.panelSectionTitle}>{title}</h4>
            <pre className={styles.mappingCode}>{formatJson(value)}</pre>
        </section>
    );
};

const levelBadge = (level: ScheduleMappingLevel | null) => {
    const normalized = (level ?? 'INFO').toLowerCase();
    return <span className={`${styles.badge} ${styles[normalized] ?? ''}`}>{levelLabel(level)}</span>;
};

const validationBadge = (status: ScheduleValidationStatus) => {
    const icon = status === 'SUCCESS' ? <CheckCircle2 size={13} /> : status === 'ERROR' ? <XCircle size={13} /> : <AlertTriangle size={13} />;
    return <span className={`${styles.badge} ${styles[status.toLowerCase()] ?? ''}`}>{icon}{validationLabels[status]}</span>;
};

const statusBadge = (status: JobStatus, enabled: boolean) => (
    <span className={`${styles.badge} ${styles[status.toLowerCase()]}`}>{enabled ? statusLabels[status] : 'Неактивно'}</span>
);

const shortClassName = (className: string) => className.split('.').pop() ?? className;

const targetTypeLabel = (targetType?: ScheduleTargetType | null) => targetType ? targetTypeLabels[targetType] : '-';

const levelLabel = (level?: ScheduleMappingLevel | null) => level ? levelLabels[level] : levelLabels.INFO;

const formatDate = (value?: string | null) => value ? new Date(value).toLocaleString('ru-RU') : '-';

const formatJson = (value: string) => {
    try {
        return JSON.stringify(JSON.parse(value), null, 2);
    } catch {
        return value;
    }
};

const actionSuccess = (kind: 'validate' | 'toggle' | 'execute') => {
    if (kind === 'validate') return 'Валидация выполнена';
    if (kind === 'toggle') return 'Статус обновлён';
    return 'Сопоставление запущено';
};
