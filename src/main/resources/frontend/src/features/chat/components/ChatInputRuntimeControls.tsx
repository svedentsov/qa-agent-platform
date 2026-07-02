import { Dispatch, FC, KeyboardEvent, MouseEvent, RefObject, SetStateAction, useEffect, useRef } from 'react';
import { Activity, Ban, Check, CornerDownLeft, MoreHorizontal, Play, X } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { SelectionPopover, selectionPopoverStyles } from '@/components/shared/molecules';
import styles from './ChatInput.module.css';

interface ChatInputRuntimeControlsProps {
    isStreaming: boolean;
    canSteerRuntime: boolean;
    runtimeControlMenuRef: RefObject<HTMLDivElement>;
    isRuntimeControlMenuOpen: boolean;
    setIsRuntimeControlMenuOpen: Dispatch<SetStateAction<boolean>>;
    handleSteerRuntimeClick: () => void | Promise<void>;
    onRequestRuntimeStatus: () => void;
    onApproveRuntime: () => boolean | Promise<boolean>;
    onRejectRuntime: () => boolean | Promise<boolean>;
    onCancelRuntime: () => boolean | Promise<boolean>;
    onResumeRuntime: () => boolean | Promise<boolean>;
    handleRuntimeControlMenuAction: (action: () => boolean | Promise<boolean>) => void;
}

export const ChatInputRuntimeControls: FC<ChatInputRuntimeControlsProps> = ({
    isStreaming,
    canSteerRuntime,
    runtimeControlMenuRef,
    isRuntimeControlMenuOpen,
    setIsRuntimeControlMenuOpen,
    handleSteerRuntimeClick,
    onRequestRuntimeStatus,
    onApproveRuntime,
    onRejectRuntime,
    onCancelRuntime,
    onResumeRuntime,
    handleRuntimeControlMenuAction,
}) => {
    const suppressNextClickRef = useRef(false);

    useEffect(() => {
        if (isRuntimeControlMenuOpen) {
            suppressNextClickRef.current = false;
        }
    }, [isRuntimeControlMenuOpen]);

    if (!isStreaming) {
        return null;
    }

    const triggerMenuAction = (action: () => boolean | Promise<boolean>) => {
        handleRuntimeControlMenuAction(action);
    };

    const handleMenuItemMouseDown = (
        event: MouseEvent<HTMLButtonElement>,
        action: () => boolean | Promise<boolean>,
    ) => {
        if (event.button !== 0) {
            return;
        }
        event.preventDefault();
        event.stopPropagation();
        suppressNextClickRef.current = true;
        triggerMenuAction(action);
    };

    const handleMenuItemKeyDown = (
        event: KeyboardEvent<HTMLButtonElement>,
        action: () => boolean | Promise<boolean>,
    ) => {
        if (event.key !== 'Enter' && event.key !== ' ') {
            return;
        }
        event.preventDefault();
        event.stopPropagation();
        suppressNextClickRef.current = true;
        triggerMenuAction(action);
    };

    const handleMenuItemClick = (
        event: MouseEvent<HTMLButtonElement>,
        action: () => boolean | Promise<boolean>,
    ) => {
        event.preventDefault();
        event.stopPropagation();
        if (suppressNextClickRef.current) {
            suppressNextClickRef.current = false;
            return;
        }
        triggerMenuAction(action);
    };

    return (
        <>
            <Tooltip content="Отправить уточняющую инструкцию" position="top">
                <button
                    type="button"
                    className={styles.toolbarButton}
                    onClick={() => void handleSteerRuntimeClick()}
                    disabled={!canSteerRuntime}
                    aria-label="Отправить уточняющую инструкцию"
                    title="Отправить уточняющую инструкцию"
                >
                    <CornerDownLeft size={18} />
                </button>
            </Tooltip>
            <Tooltip content="Проверить статус агентского режима" position="top">
                <button
                    type="button"
                    className={styles.toolbarButton}
                    onClick={onRequestRuntimeStatus}
                    aria-label="Проверить статус агентского режима"
                    title="Проверить статус агентского режима"
                >
                    <Activity size={18} />
                </button>
            </Tooltip>
            <div
                ref={runtimeControlMenuRef}
                className={styles.runtimeControlMenu}
                onClick={(event) => event.stopPropagation()}
            >
                <Tooltip content="Действия агентского режима" position="top">
                    <button
                        type="button"
                        className={`${styles.toolbarButton} ${isRuntimeControlMenuOpen ? styles.toolbarButtonActive : ''}`}
                        onClick={() => setIsRuntimeControlMenuOpen((open) => !open)}
                        aria-label="Действия агентского режима"
                        title="Действия агентского режима"
                        aria-haspopup="menu"
                        aria-expanded={isRuntimeControlMenuOpen}
                    >
                        <MoreHorizontal size={18} />
                    </button>
                </Tooltip>
                {isRuntimeControlMenuOpen && (
                    <SelectionPopover align="end" size="md" role="menu" aria-label="Действия агентского режима">
                        <div className={selectionPopoverStyles.list}>
                            <button
                                type="button"
                                className={selectionPopoverStyles.item}
                                role="menuitem"
                                onMouseDown={(event) => handleMenuItemMouseDown(event, onApproveRuntime)}
                                onKeyDown={(event) => handleMenuItemKeyDown(event, onApproveRuntime)}
                                onClick={(event) => handleMenuItemClick(event, onApproveRuntime)}
                            >
                                <span className={selectionPopoverStyles.itemContent}>
                                    <span className={selectionPopoverStyles.itemTitle}>Подтвердить действие</span>
                                    <span className={selectionPopoverStyles.itemDescription}>Продолжить ожидающий путь после подтверждения</span>
                                </span>
                                <Check size={16} className={selectionPopoverStyles.itemCheck} />
                            </button>
                            <button
                                type="button"
                                className={selectionPopoverStyles.item}
                                role="menuitem"
                                onMouseDown={(event) => handleMenuItemMouseDown(event, onRejectRuntime)}
                                onKeyDown={(event) => handleMenuItemKeyDown(event, onRejectRuntime)}
                                onClick={(event) => handleMenuItemClick(event, onRejectRuntime)}
                            >
                                <span className={selectionPopoverStyles.itemContent}>
                                    <span className={selectionPopoverStyles.itemTitle}>Отклонить действие</span>
                                    <span className={selectionPopoverStyles.itemDescription}>Остановить ожидающее действие с побочным эффектом</span>
                                </span>
                                <X size={16} className={selectionPopoverStyles.itemCheck} />
                            </button>
                            <button
                                type="button"
                                className={selectionPopoverStyles.item}
                                role="menuitem"
                                onMouseDown={(event) => handleMenuItemMouseDown(event, onCancelRuntime)}
                                onKeyDown={(event) => handleMenuItemKeyDown(event, onCancelRuntime)}
                                onClick={(event) => handleMenuItemClick(event, onCancelRuntime)}
                            >
                                <span className={selectionPopoverStyles.itemContent}>
                                    <span className={selectionPopoverStyles.itemTitle}>Отменить выполнение</span>
                                    <span className={selectionPopoverStyles.itemDescription}>Завершить активный агентский запуск командой отмены</span>
                                </span>
                                <Ban size={16} className={selectionPopoverStyles.itemCheck} />
                            </button>
                            <button
                                type="button"
                                className={selectionPopoverStyles.item}
                                role="menuitem"
                                onMouseDown={(event) => handleMenuItemMouseDown(event, onResumeRuntime)}
                                onKeyDown={(event) => handleMenuItemKeyDown(event, onResumeRuntime)}
                                onClick={(event) => handleMenuItemClick(event, onResumeRuntime)}
                            >
                                <span className={selectionPopoverStyles.itemContent}>
                                    <span className={selectionPopoverStyles.itemTitle}>Возобновить выполнение</span>
                                    <span className={selectionPopoverStyles.itemDescription}>Продолжить после восстанавливаемой паузы</span>
                                </span>
                                <Play size={16} className={selectionPopoverStyles.itemCheck} />
                            </button>
                        </div>
                    </SelectionPopover>
                )}
            </div>
        </>
    );
};
