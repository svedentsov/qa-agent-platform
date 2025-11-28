import React, { FC, DragEvent } from 'react';
import { FileCode2, X, Save, RotateCcw, GitCompare, Download, Copy, Check } from 'lucide-react';
import { usePromptStore } from '../usePromptStore';
import { Tooltip } from '../../../components/Tooltip';
import styles from './EditorToolbar.module.css';

interface EditorToolbarProps {
    onSave: () => void;
    onReset: () => void;
    onDownload: () => void;
    onCopy: () => void;
    isSaving: boolean;
    isResetting: boolean;
    showDiff: boolean;
    onToggleDiff: () => void;
    isCopied: boolean;
}

export const EditorToolbar: FC<EditorToolbarProps> = ({
    onSave, onReset, onDownload, onCopy, isSaving, isResetting, showDiff, onToggleDiff, isCopied
}) => {
    const { tabs, activeTabId, previewTabId, setActiveTab, closeTab, moveTab } = usePromptStore();
    const activeTab = tabs.find(t => t.id === activeTabId);

    const handleDragStart = (e: DragEvent<HTMLDivElement>, index: number) => {
        e.dataTransfer.setData('text/plain', index.toString());
        e.dataTransfer.effectAllowed = 'move';
    };

    const handleDragOver = (e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.dataTransfer.dropEffect = 'move';
    };

    const handleDrop = (e: DragEvent<HTMLDivElement>, targetIndex: number) => {
        e.preventDefault();
        const sourceIndexStr = e.dataTransfer.getData('text/plain');
        if (sourceIndexStr) {
            const sourceIndex = parseInt(sourceIndexStr, 10);
            moveTab(sourceIndex, targetIndex);
        }
    };

    return (
        <div className={styles.toolbar}>
            <div className={`${styles.tabsContainer} customScrollbar`}>
                {tabs.map((tab, index) => (
                    <div
                        key={tab.id}
                        className={`${styles.tab} ${tab.id === activeTabId ? styles.active : ''} ${tab.id === previewTabId ? styles.preview : ''}`}
                        onClick={() => setActiveTab(tab.id)}
                        draggable
                        onDragStart={(e) => handleDragStart(e, index)}
                        onDragOver={handleDragOver}
                        onDrop={(e) => handleDrop(e, index)}
                    >
                        {tab.isDirty ? (
                             <div className={styles.indicator} />
                        ) : (
                             <div className={styles.iconWrapper}>
                                <FileCode2 size={14} className={styles.icon} />
                             </div>
                        )}
                        <span className={styles.name}>{tab.id}</span>
                        <button
                            className={styles.close}
                            onClick={(e) => { e.stopPropagation(); closeTab(tab.id); }}
                        >
                            <X size={14} />
                        </button>
                    </div>
                ))}
            </div>

            <div className={styles.actions}>
                <Tooltip content="Скачать" position="bottom">
                    <button className={styles.btn} onClick={onDownload}><Download size={16}/></button>
                </Tooltip>
                <div className={styles.divider} />
                <Tooltip content="Сбросить" position="bottom">
                    <button className={styles.btn} onClick={onReset} disabled={isResetting}><RotateCcw size={16}/></button>
                </Tooltip>
                <Tooltip content="Сохранить (Ctrl+S)" position="bottom">
                    <button
                        className={`${styles.btn} ${activeTab?.isDirty ? styles.primary : ''}`}
                        onClick={onSave}
                        // ИЗМЕНЕНИЕ: Кнопка доступна всегда, кроме момента сохранения
                        disabled={isSaving}
                        aria-label="Сохранить"
                    >
                        <Save size={16}/>
                    </button>
                </Tooltip>
                <div className={styles.divider} />
                <Tooltip content="Diff" position="bottom">
                    <button
                        className={`${styles.btn} ${showDiff ? styles.activeBtn : ''}`}
                        onClick={onToggleDiff}
                    >
                        <GitCompare size={16}/>
                    </button>
                </Tooltip>
                <Tooltip content={isCopied ? "Скопировано" : "Копировать"} position="bottom">
                    <button className={styles.btn} onClick={onCopy}>
                        {isCopied ? <Check size={16}/> : <Copy size={16}/>}
                    </button>
                </Tooltip>
            </div>
        </div>
    );
};
