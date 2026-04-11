import React, { useState } from 'react';
import toast from 'react-hot-toast';
import { 
    JobTriggerType 
} from '../types/schedule.types';
import { Modal, FormField, FormFieldsGrid } from '../../../components';
import { Button } from '../../../components/elements';
import * as api from '../api/scheduleApi';
import styles from './CreateJobModal.module.css';

interface CreateJobModalProps {
    isOpen: boolean;
    onClose: () => void;
    onSuccess: () => void;
}

interface FormData {
    name: string;
    description: string;
    triggerType: JobTriggerType;
    cronExpression: string;
    intervalMs: number | null;
    executeAt: string;
    handlerClass: string;
    parameters: string;
    maxRetries: number;
    timeoutMs: number;
    enabled: boolean;
}

const initialFormData: FormData = {
    name: '',
    description: '',
    triggerType: 'CRON',
    cronExpression: '',
    intervalMs: null,
    executeAt: '',
    handlerClass: '',
    parameters: '',
    maxRetries: 3,
    timeoutMs: 60000,
    enabled: true,
};

export const CreateJobModal: React.FC<CreateJobModalProps> = ({ isOpen, onClose, onSuccess }) => {
    const [formData, setFormData] = useState<FormData>(initialFormData);
    const [isSubmitting, setIsSubmitting] = useState(false);

    const handleSubmit = async (e: React.FormEvent) => {
        e.preventDefault();
        setIsSubmitting(true);
        
        try {
            const request = {
                name: formData.name,
                description: formData.description,
                triggerType: formData.triggerType,
                cronExpression: formData.triggerType === 'CRON' ? formData.cronExpression : null,
                intervalMs: formData.triggerType === 'INTERVAL' ? formData.intervalMs : null,
                executeAt: formData.triggerType === 'ONE_TIME' && formData.executeAt ? new Date(formData.executeAt).toISOString() : null,
                handlerClass: formData.handlerClass,
                parameters: formData.parameters || null,
                maxRetries: formData.maxRetries,
                timeoutMs: formData.timeoutMs,
                enabled: formData.enabled,
            };
            
            await api.createJob(request);
            toast.success('Задача создана');
            onSuccess();
            onClose();
            setFormData(initialFormData);
        } catch (error: unknown) {
            const message = error instanceof Error ? error.message : 'Не удалось создать задачу';
            toast.error(`Ошибка: ${message}`);
        } finally {
            setIsSubmitting(false);
        }
    };

    const renderTriggerField = () => {
        switch (formData.triggerType) {
            case 'CRON':
                return (
                    <FormField label="Cron выражение">
                        <input
                            type="text"
                            className={styles.input}
                            value={formData.cronExpression}
                            onChange={(e) => setFormData({ ...formData, cronExpression: e.target.value })}
                            placeholder="0 * * * *"
                            required
                        />
                    </FormField>
                );
            case 'INTERVAL':
                return (
                    <FormField label="Интервал (мс)">
                        <input
                            type="number"
                            className={styles.input}
                            value={formData.intervalMs || ''}
                            onChange={(e) => setFormData({ ...formData, intervalMs: parseInt(e.target.value) || null })}
                            placeholder="60000"
                            required
                        />
                    </FormField>
                );
            case 'ONE_TIME':
                return (
                    <FormField label="Время запуска">
                        <input
                            type="datetime-local"
                            className={styles.input}
                            value={formData.executeAt}
                            onChange={(e) => setFormData({ ...formData, executeAt: e.target.value })}
                            required
                        />
                    </FormField>
                );
            default:
                return null;
        }
    };

    const footer = (
        <>
            <Button variant="secondary" onClick={onClose} disabled={isSubmitting}>
                Отмена
            </Button>
            <Button variant="primary" type="submit" form="create-job-form" disabled={isSubmitting}>
                {isSubmitting ? 'Создание...' : 'Создать'}
            </Button>
        </>
    );

    return (
        <Modal
            isOpen={isOpen}
            onClose={onClose}
            title="Создать задачу"
            footer={footer}
        >
            <form id="create-job-form" onSubmit={handleSubmit}>
                <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>
                    <FormField label="Название *">
                        <input
                            type="text"
                            className={styles.input}
                            value={formData.name}
                            onChange={(e) => setFormData({ ...formData, name: e.target.value })}
                            required
                        />
                    </FormField>

                    <FormField label="Описание">
                        <textarea
                            className={styles.textarea}
                            value={formData.description}
                            onChange={(e) => setFormData({ ...formData, description: e.target.value })}
                            rows={2}
                        />
                    </FormField>

                    <FormField label="Тип триггера *">
                        <select
                            className={styles.select}
                            value={formData.triggerType}
                            onChange={(e) => setFormData({ ...formData, triggerType: e.target.value as JobTriggerType })}
                        >
                            <option value="CRON">Cron</option>
                            <option value="INTERVAL">Интервал</option>
                            <option value="ONE_TIME">Однократно</option>
                        </select>
                    </FormField>

                    {renderTriggerField()}

                    <FormField label="Обработчик *">
                        <input
                            type="text"
                            className={styles.input}
                            value={formData.handlerClass}
                            onChange={(e) => setFormData({ ...formData, handlerClass: e.target.value })}
                            placeholder="com.svedentsov.qa.schedule.handlers.MyJobHandler"
                            required
                        />
                    </FormField>

                    <FormField label="Параметры (JSON)">
                        <textarea
                            className={styles.textarea}
                            value={formData.parameters}
                            onChange={(e) => setFormData({ ...formData, parameters: e.target.value })}
                            rows={3}
                            placeholder='{"key": "value"}'
                        />
                    </FormField>

                    <FormFieldsGrid>
                        <FormField label="Макс. попыток">
                            <input
                                type="number"
                                className={styles.input}
                                value={formData.maxRetries}
                                onChange={(e) => setFormData({ ...formData, maxRetries: parseInt(e.target.value) || 0 })}
                                min={0}
                            />
                        </FormField>

                        <FormField label="Таймаут (мс)">
                            <input
                                type="number"
                                className={styles.input}
                                value={formData.timeoutMs}
                                onChange={(e) => setFormData({ ...formData, timeoutMs: parseInt(e.target.value) || 0 })}
                                min={0}
                            />
                        </FormField>
                    </FormFieldsGrid>

                    <FormField label="">
                        <label className={styles.checkboxLabel}>
                            <input
                                type="checkbox"
                                checked={formData.enabled}
                                onChange={(e) => setFormData({ ...formData, enabled: e.target.checked })}
                            />
                            Включено
                        </label>
                    </FormField>
                </div>
            </form>
        </Modal>
    );
};