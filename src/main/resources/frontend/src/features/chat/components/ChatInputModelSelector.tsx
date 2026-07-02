import { Dispatch, FC, RefObject, SetStateAction } from 'react';
import { Check, Loader2 } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { SelectionPopover, selectionPopoverStyles } from '@/components/shared/molecules';
import { ModelOption } from './chatInputModels';
import styles from './ChatInput.module.css';

interface ChatInputModelSelectorProps {
    modelSelectorRef: RefObject<HTMLDivElement>;
    isModelMenuOpen: boolean;
    setIsModelMenuOpen: Dispatch<SetStateAction<boolean>>;
    isLoading: boolean;
    isModelsLoading: boolean;
    chatModelCount: number;
    selectedModel: ModelOption;
    modelOptions: ModelOption[];
    selectModel: (modelName: string) => void;
}

export const ChatInputModelSelector: FC<ChatInputModelSelectorProps> = ({
    modelSelectorRef,
    isModelMenuOpen,
    setIsModelMenuOpen,
    isLoading,
    isModelsLoading,
    chatModelCount,
    selectedModel,
    modelOptions,
    selectModel,
}) => (
    <div
        ref={modelSelectorRef}
        className={styles.modelSelector}
        onClick={(event) => event.stopPropagation()}
    >
        <Tooltip content={`Модель: ${selectedModel.label}`} position="top">
            <button
                type="button"
                className={`${styles.modelButton} ${isModelMenuOpen ? styles.modelButtonActive : ''}`}
                onClick={() => setIsModelMenuOpen((open) => !open)}
                onKeyDown={(event) => {
                    if (event.key === 'Escape') {
                        setIsModelMenuOpen(false);
                    }
                }}
                disabled={isLoading}
                aria-haspopup="menu"
                aria-expanded={isModelMenuOpen}
                aria-label={`Выбрать модель: ${selectedModel.label}`}
                title={`Модель: ${selectedModel.label}`}
            >
                <span className={styles.modelButtonText}>{selectedModel.label}</span>
            </button>
        </Tooltip>
        {isModelMenuOpen && (
            <SelectionPopover align="end" size="md" role="menu" aria-label="Выбор модели">
                <div className={selectionPopoverStyles.list}>
                    {modelOptions.map((option) => {
                        const isSelected = option.value === selectedModel.value;
                        return (
                            <button
                                key={option.value || 'auto'}
                                type="button"
                                className={`${selectionPopoverStyles.item} ${isSelected ? selectionPopoverStyles.itemActive : ''}`}
                                onClick={() => selectModel(option.value)}
                                role="menuitemradio"
                                aria-checked={isSelected}
                            >
                                <span className={selectionPopoverStyles.itemContent}>
                                    <span className={selectionPopoverStyles.itemTitle}>{option.label}</span>
                                    <span className={selectionPopoverStyles.itemDescription}>{option.description}</span>
                                </span>
                                {isSelected && <Check size={16} className={selectionPopoverStyles.itemCheck} />}
                            </button>
                        );
                    })}
                    {isModelsLoading && (
                        <div className={selectionPopoverStyles.status}>
                            <Loader2 size={14} className="animate-spin" />
                            <span>Загрузка моделей</span>
                        </div>
                    )}
                    {!isModelsLoading && chatModelCount === 0 && (
                        <div className={selectionPopoverStyles.status}>Нет доступных чат-моделей</div>
                    )}
                </div>
            </SelectionPopover>
        )}
    </div>
);
