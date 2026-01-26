import React, { FC } from 'react';
import { HardDrive, Cpu, Layers, Trash2 } from 'lucide-react';
import { OllamaModel } from '../../../types';
import { formatFileSize } from '../../../utils/formatters';
import styles from './ModelRow.module.css';

interface ModelRowProps {
    model: OllamaModel & { activeRoles?: string[] };
    isDefault?: boolean;
    onDelete: () => void;
}

export const ModelRow: FC<ModelRowProps> = ({ model, onDelete }) => {
    // Extract only the name part for clean display
    const [name] = (model.name || 'Unknown').split(':');

    const quantization = model.details?.quantization_level || '-';
    const paramSize = model.details?.parameter_size || '-';
    const hasActiveRoles = model.activeRoles && model.activeRoles.length > 0;

    // Date formatting
    let dateStr = '-';
    if (model.modified_at) {
        try {
            const date = new Date(model.modified_at);
            if (!isNaN(date.getTime())) {
                 dateStr = new Intl.DateTimeFormat('ru-RU', {
                     year: 'numeric', month: 'short', day: 'numeric'
                 }).format(date);
            }
        } catch (e) {}
    }

    const handleDeleteClick = (e: React.MouseEvent) => {
        e.stopPropagation();
        if (hasActiveRoles) {
            alert(`Невозможно удалить модель "${model.name}", так как она используется в настройках для ролей: ${model.activeRoles?.join(', ')}. \n\nПожалуйста, измените настройки в разделе "Система & AI" -> "Подключение к LLM" перед удалением.`);
            return;
        }
        onDelete();
    };

    return (
        <div role="row" className={styles.row}>
            {/* 1. Model Name + Roles */}
            <div role="gridcell" className={styles.cellName}>
                <div className={styles.iconWrapper}>
                    <Cpu size={18} />
                </div>
                <div className={styles.nameContent}>
                    {/* Убрали flexWrap и добавили overflow для гарантии одной строки */}
                    <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', whiteSpace: 'nowrap', overflow: 'hidden' }}>
                        <span className={styles.modelName} title={model.name}>{name}</span>

                        {/* Бейджи активных ролей */}
                        {model.activeRoles?.map(role => (
                            <span key={role} style={{
                                fontSize: '0.65rem',
                                padding: '0.1rem 0.4rem',
                                borderRadius: '4px',
                                backgroundColor: 'hsl(var(--primary) / 0.1)',
                                color: 'hsl(var(--primary))',
                                fontWeight: 600,
                                border: '1px solid hsl(var(--primary) / 0.2)',
                                flexShrink: 0 // Бейджи не сжимаются
                            }}>
                                {role}
                            </span>
                        ))}
                    </div>
                    {/* УДАЛЕНО: <span className={styles.modelTag}>{model.name}</span> */}
                </div>
            </div>

            {/* 2. Parameters */}
            <div role="gridcell" className={styles.cellInfo}>
                <span className={styles.paramSize} title="Parameter Count">
                    {paramSize}
                </span>
            </div>

            {/* 3. Quantization */}
            <div role="gridcell" className={styles.cellInfo}>
                <Layers size={14} className={styles.cellIcon} />
                <span title={quantization}>{quantization}</span>
            </div>

            {/* 4. Size */}
            <div role="gridcell" className={styles.cellInfo}>
                <HardDrive size={14} className={styles.cellIcon} />
                <span>{formatFileSize(model.size || 0)}</span>
            </div>

            {/* 5. Updated Date */}
            <div role="gridcell" className={styles.cellInfo}>
                <span className={styles.dateText}>{dateStr}</span>
            </div>

            {/* 6. Actions */}
            <div role="gridcell" className={styles.cellActions}>
                <button
                    className={`${styles.actionBtn} ${styles.deleteBtn}`}
                    onClick={handleDeleteClick}
                    title={hasActiveRoles ? "Модель используется системой (удаление запрещено)" : "Удалить модель"}
                    style={{
                        opacity: hasActiveRoles ? 0.3 : 1,
                        cursor: hasActiveRoles ? 'not-allowed' : 'pointer'
                    }}
                >
                    <Trash2 size={16} />
                </button>
            </div>
        </div>
    );
};
