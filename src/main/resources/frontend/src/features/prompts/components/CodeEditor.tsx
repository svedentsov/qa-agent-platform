import React, { FC, useRef, useMemo } from 'react';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { usePromptStore } from '../usePromptStore';
import { useDebounce } from '../../../hooks/useDebounce';
import sharedStyles from '../styles/shared.module.css';
import styles from './CodeEditor.module.css';

interface CodeEditorProps {
    content: string;
    onChange: (val: string) => void;
    hideLineNumbers?: boolean;
}

export const CodeEditor: FC<CodeEditorProps> = ({ content, onChange, hideLineNumbers = false }) => {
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

        if (textareaRef.current && textareaRef.current !== e.target) {
            textareaRef.current.scrollTop = scrollTop;
            textareaRef.current.scrollLeft = scrollLeft;
        }
        if (backdropRef.current && backdropRef.current !== e.target) {
            backdropRef.current.scrollTop = scrollTop;
            backdropRef.current.scrollLeft = scrollLeft;
        }
        if (lineNumsRef.current && lineNumsRef.current !== e.target) {
            lineNumsRef.current.scrollTop = scrollTop;
        }

        requestAnimationFrame(() => { isScrollingRef.current = false; });
    };

    const lines = useMemo(() => content.split('\n').length, [content]);
    const lineNumbers = Array.from({ length: Math.max(1, lines) }, (_, i) => i + 1);

    return (
        <div className={`${styles.container} ${hideLineNumbers ? styles.noBorder : ''}`}>
            {!hideLineNumbers && (
                <div ref={lineNumsRef} className={sharedStyles.lineNumbers} onScroll={handleScroll}>
                    {lineNumbers.map(n => <div key={n}>{n}</div>)}
                </div>
            )}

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
                />
            </div>
        </div>
    );
};
