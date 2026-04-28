import React, { FC, useEffect, useMemo, useState } from 'react';
import { WandSparkles } from 'lucide-react';
import { Modal } from '../../../components/Modal';
import { Button, Input, Textarea } from '../../../components/elements';
import { PromptVariable, UserPrompt } from '../../prompts/types';
import { PromptPreview } from './PromptPreview';
import styles from './PromptVariableDialog.module.css';

interface PromptVariableDialogProps {
    prompt: UserPrompt | null;
    variables: PromptVariable[];
    applyLabel?: string;
    onClose: () => void;
    onApply: (values: Record<string, unknown>) => Promise<void>;
}

const valueToString = (value: unknown) => value == null ? '' : String(value);

const renderPreview = (content: string, values: Record<string, string>) =>
    content.replace(/\{\{([^}]+)}}/g, (match, rawName: string) => {
        const name = rawName.trim();
        return values[name]?.trim() ? values[name] : match;
    });

export const PromptVariableDialog: FC<PromptVariableDialogProps> = ({
    prompt,
    variables,
    applyLabel = 'Вставить',
    onClose,
    onApply,
}) => {
    const [values, setValues] = useState<Record<string, string>>({});
    const [isApplying, setIsApplying] = useState(false);

    useEffect(() => {
        const initialValues = variables.reduce<Record<string, string>>((acc, variable) => {
            acc[variable.name] = valueToString(variable.defaultValue);
            return acc;
        }, {});
        setValues(initialValues);
    }, [variables, prompt?.id]);

    const missingRequired = useMemo(
        () => variables.filter(variable => variable.required !== false && !values[variable.name]?.trim()),
        [variables, values]
    );

    const preview = useMemo(
        () => prompt ? renderPreview(prompt.content, values) : '',
        [prompt, values]
    );

    if (!prompt) return null;

    const handleApply = async () => {
        if (missingRequired.length > 0) return;

        setIsApplying(true);
        try {
            await onApply(values);
        } finally {
            setIsApplying(false);
        }
    };

    return (
        <Modal
            isOpen={Boolean(prompt)}
            onClose={onClose}
            title="Заполнить переменные промпта"
            maxWidth="680px"
            footer={
                <div className={styles.footer}>
                    <Button variant="ghost" onClick={onClose} disabled={isApplying}>
                        Отмена
                    </Button>
                    <Button
                        variant="primary"
                        onClick={handleApply}
                        loading={isApplying}
                        disabled={missingRequired.length > 0}
                        icon={<WandSparkles size={16} />}
                    >
                        {applyLabel}
                    </Button>
                </div>
            }
        >
            <div className={styles.dialogBody}>
                <div className={styles.summary}>
                    <p className={styles.promptName}>{prompt.name}</p>
                    {prompt.description && (
                        <p className={styles.promptDescription}>{prompt.description}</p>
                    )}
                </div>

                <div className={styles.fields}>
                    {variables.map(variable => {
                        const value = values[variable.name] ?? '';
                        const isLongValue = variable.type === 'JSON' || variable.type === 'LIST';
                        return (
                            <div key={variable.name} className={styles.field}>
                                <div className={styles.labelRow}>
                                    <label className={styles.label}>
                                        {variable.name}
                                        {variable.required !== false && <span className={styles.required}> *</span>}
                                    </label>
                                    {variable.type && <span className={styles.hint}>{variable.type}</span>}
                                </div>
                                {variable.description && (
                                    <span className={styles.hint}>{variable.description}</span>
                                )}
                                {isLongValue ? (
                                    <Textarea
                                        rows={4}
                                        value={value}
                                        placeholder={variable.example || variable.defaultValue || 'Введите значение'}
                                        onChange={event => setValues(prev => ({ ...prev, [variable.name]: event.target.value }))}
                                    />
                                ) : (
                                    <Input
                                        value={value}
                                        placeholder={variable.example || variable.defaultValue || 'Введите значение'}
                                        onChange={event => setValues(prev => ({ ...prev, [variable.name]: event.target.value }))}
                                    />
                                )}
                            </div>
                        );
                    })}
                </div>

                <PromptPreview text={preview} />
            </div>
        </Modal>
    );
};
