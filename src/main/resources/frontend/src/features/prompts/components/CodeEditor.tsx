import React, { FC, useRef, useMemo } from 'react';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { usePromptStore } from '../usePromptStore';
import { useDebounce } from '../../../hooks/useDebounce';
import styles from './CodeEditor.module.css';

interface CodeEditorProps {
    content: string;
    onChange: (val: string) => void;
}

export const CodeEditor: FC<CodeEditorProps> = ({ content, onChange }) => {
    const { searchTerm } = usePromptStore();
    const debouncedSearch = useDebounce(searchTerm, 300);

    const textareaRef = useRef<HTMLTextAreaElement>(null);
    const backdropRef = useRef<HTMLDivElement>(null);
    const lineNumsRef = useRef<HTMLDivElement>(null);
    const isScrollingRef = useRef(false);

    const handleScroll = (e: React.UIEvent<HTMLElement>) => {
        if (isScrollingRef.current) return;
        isScrollingRef.current = true;

        const { scrollTop, scrollLeft } = e.currentTarget;
        const refs = [textareaRef, backdropRef, lineNumsRef];

        refs.forEach(ref => {
            if (ref.current && ref.current !== e.target) {
                ref.current.scrollTop = scrollTop;
                if (ref !== lineNumsRef) ref.current.scrollLeft = scrollLeft;
            }
        });

        requestAnimationFrame(() => { isScrollingRef.current = false; });
    };

    const lines = useMemo(() => content.split('\n').length, [content]);
    const lineNumbers = Array.from({ length: Math.max(1, lines) }, (_, i) => i + 1);

    return (
        <div className={styles.container}>
            <div ref={lineNumsRef} className={styles.lineNumbers} onScroll={handleScroll}>
                {lineNumbers.map(n => <div key={n}>{n}</div>)}
            </div>

            <div className={styles.editorWrapper}>
                <div
                    ref={backdropRef}
                    className={`${styles.layer} ${styles.backdrop} customScrollbar`}
                    onScroll={handleScroll}
                >
                    <TextHighlighter highlight={debouncedSearch}>{content + ' '}</TextHighlighter>
                </div>
                <textarea
                    ref={textareaRef}
                    className={`${styles.layer} ${styles.textarea} customScrollbar`}
                    value={content}
                    onChange={e => onChange(e.target.value)}
                    onScroll={handleScroll}
                    spellCheck={false}
                    placeholder="Введите текст промпта..."
                />
            </div>
        </div>
    );
};
