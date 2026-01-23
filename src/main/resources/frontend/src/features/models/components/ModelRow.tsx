import React, { FC } from 'react';
import { HardDrive, Cpu, Layers, Trash2 } from 'lucide-react';
import { OllamaModel } from '../../../types';
import { formatFileSize } from '../../../utils/formatters';
import styles from './ModelRow.module.css';

interface ModelRowProps {
    model: OllamaModel;
    isDefault: boolean;
    onDelete: () => void;
}

export const ModelRow: FC<ModelRowProps> = ({ model, isDefault, onDelete }) => {
    // Extract only the name part, ignoring the tag for display
    const [name] = (model.name || 'Unknown').split(':');

    const quantization = model.details?.quantization_level || '-';
    const paramSize = model.details?.parameter_size || '-';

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

    return (
        <div role="row" className={styles.row}>
            {/* 1. Model Name */}
            <div role="gridcell" className={styles.cellName}>
                <div className={styles.iconWrapper}>
                    <Cpu size={18} />
                </div>
                <div className={styles.nameContent}>
                    <span className={styles.modelName} title={model.name}>{name}</span>
                    {/* Tag and Default badge removed as requested */}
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
                    onClick={(e) => { e.stopPropagation(); onDelete(); }}
                    title="Delete"
                >
                    <Trash2 size={16} />
                </button>
            </div>
        </div>
    );
};
