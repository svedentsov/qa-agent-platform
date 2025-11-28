import React, { FC, useMemo, useState, useRef } from 'react';
import * as Diff from 'diff';
import { CodeEditor } from './CodeEditor';
import styles from './DiffViewer.module.css';

interface DiffViewerProps {
    original: string;
    modified: string;
    onModifiedChange: (newContent: string) => void;
}

export const DiffViewer: FC<DiffViewerProps> = ({ original, modified, onModifiedChange }) => {
    const [splitRatio, setSplitRatio] = useState(50);
    const containerRef = useRef<HTMLDivElement>(null);
    const leftScrollRef = useRef<HTMLDivElement>(null);
    // Используем реф для доступа к DOM элементу CodeEditor (textarea внутри него)
    // CodeEditor должен прокидывать или мы находим через querySelector
    const rightPaneRef = useRef<HTMLDivElement>(null);

    const handleMouseDown = (e: React.MouseEvent) => {
        e.preventDefault();
        const startX = e.clientX;
        const startWidth = containerRef.current?.getBoundingClientRect().width || 0;

        const onMouseMove = (moveEvent: MouseEvent) => {
            if (startWidth === 0) return;
            const deltaX = moveEvent.clientX - startX;
            const newRatio = Math.min(90, Math.max(10, splitRatio + (deltaX / startWidth) * 100));
            setSplitRatio(newRatio);
        };

        const onMouseUp = () => {
            document.removeEventListener('mousemove', onMouseMove);
            document.removeEventListener('mouseup', onMouseUp);
        };

        document.addEventListener('mousemove', onMouseMove);
        document.addEventListener('mouseup', onMouseUp);
    };

    // Генерация визуализации для левой панели с учетом выравнивания
    const { leftContentNodes, lineNumbers } = useMemo(() => {
        const diffs = Diff.diffLines(original, modified);
        const nodes: React.ReactNode[] = [];
        const numbers: (number | null)[] = [];

        let originalLineIndex = 1;

        diffs.forEach((part, i) => {
            // Убираем возможный пустой токен в конце, который создает diffLines
            let lines = part.value.split('\n');
            if (lines.length > 0 && lines[lines.length - 1] === '') {
                lines.pop();
            }

            if (part.added) {
                // Строки добавлены справа -> слева нужно вставить пустое место (spacer), чтобы выровнять
                lines.forEach((_, idx) => {
                    nodes.push(
                        <div key={`add-${i}-${idx}`} className={`${styles.line} ${styles.spacer}`}>
                            &nbsp;
                        </div>
                    );
                    numbers.push(null); // Нет номера строки для пустоты
                });
            } else if (part.removed) {
                // Строки удалены справа -> слева они есть (помечены красным)
                // Правая панель (textarea) их просто не покажет, так что она "поднимется"
                // Это рассинхронит вид, если мы редактируем справа.
                // НО: Так как мы используем CodeEditor справа, мы не можем вставить туда "призрачные" строки.
                // Поэтому в режиме редактирования (Modified) мы не можем идеально выровнять удаленные строки.
                // Мы просто показываем их слева.
                lines.forEach((line, idx) => {
                    nodes.push(
                        <div key={`rem-${i}-${idx}`} className={`${styles.line} ${styles.removed}`}>
                            {line || ' '}
                        </div>
                    );
                    numbers.push(originalLineIndex++);
                });
            } else {
                // Строки без изменений
                lines.forEach((line, idx) => {
                    nodes.push(
                        <div key={`norm-${i}-${idx}`} className={styles.line}>
                            {line || ' '}
                        </div>
                    );
                    numbers.push(originalLineIndex++);
                });
            }
        });

        return { leftContentNodes: nodes, lineNumbers: numbers };
    }, [original, modified]);

    const handleScroll = (e: React.UIEvent<HTMLDivElement>, source: 'left' | 'right') => {
        const targetTop = e.currentTarget.scrollTop;

        if (source === 'left' && rightPaneRef.current) {
            // Синхронизируем правую панель (находим textarea внутри CodeEditor)
            const rightTextarea = rightPaneRef.current.querySelector('textarea');
            // А также другие скроллящиеся слои CodeEditor
            const rightLayers = rightPaneRef.current.querySelectorAll('.customScrollbar'); // Если мы добавим класс скролла туда

            if (rightTextarea) rightTextarea.scrollTop = targetTop;
            // CodeEditor внутри имеет свою синхронизацию, нам нужно воздействовать на его триггер (textarea)
        }
        else if (source === 'right' && leftScrollRef.current) {
            leftScrollRef.current.scrollTop = targetTop;
        }
    };

    return (
        <div className={styles.diffContainer} ref={containerRef}>
            <div className={styles.pane} style={{ width: `${splitRatio}%` }}>
                <div className={styles.header}>Original (Read-only)</div>
                <div className={styles.editorBody}>
                     <div className={styles.lineNumbers}>
                        {lineNumbers.map((n, i) => (
                            <div key={i}>{n !== null ? n : '\u00A0'}</div>
                        ))}
                    </div>
                    <div
                        className={`${styles.content} customScrollbar`}
                        ref={leftScrollRef}
                        onScroll={(e) => handleScroll(e, 'left')}
                    >
                        {leftContentNodes}
                    </div>
                </div>
            </div>

            <div className={styles.resizer} onMouseDown={handleMouseDown} />

            <div
                className={styles.pane}
                style={{ width: `${100 - splitRatio}%` }}
                ref={rightPaneRef}
                // Добавляем capture-слушатель, так как скролл происходит внутри CodeEditor
                onScrollCapture={(e) => {
                    // Проверяем, что скроллит именно textarea или слой редактора
                    if ((e.target as HTMLElement).tagName === 'TEXTAREA') {
                        handleScroll(e as any, 'right');
                    }
                }}
            >
                <div className={styles.header}>Modified (Editable)</div>
                <CodeEditor
                    content={modified}
                    onChange={onModifiedChange}
                />
            </div>
        </div>
    );
};
