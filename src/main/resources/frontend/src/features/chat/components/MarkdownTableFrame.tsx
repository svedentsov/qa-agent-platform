import React, { FC, useCallback, useEffect, useRef, useState } from 'react';
import { Check, Copy, Download } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { FloatingActionGroup } from '../../../components/shared/molecules';
import styles from './ChatMessage.module.css';

interface MarkdownTableFrameProps extends React.TableHTMLAttributes<HTMLTableElement> {
  children: React.ReactNode;
}

const TABLE_SHADOW_THRESHOLD = 1;

const getTableRows = (table: HTMLTableElement | null): string[][] => {
  if (!table) {
    return [];
  }

  return Array.from(table.rows).map((row) => (
    Array.from(row.cells).map((cell) => cell.innerText.replace(/\s+/g, ' ').trim())
  ));
};

const copyText = async (text: string): Promise<void> => {
  const textarea = document.createElement('textarea');
  const fallbackCopy = () => {
    textarea.value = text;
    textarea.setAttribute('readonly', '');
    textarea.style.position = 'fixed';
    textarea.style.left = '-9999px';
    document.body.appendChild(textarea);
    textarea.select();
    document.execCommand('copy');
    document.body.removeChild(textarea);
  };

  if (navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return;
    } catch {
      fallbackCopy();
      return;
    }
  }

  fallbackCopy();
};

const escapeCsvCell = (value: string): string => {
  const normalized = value.replace(/\r?\n/g, ' ');
  return /[",\n]/.test(normalized) ? `"${normalized.replace(/"/g, '""')}"` : normalized;
};

const updateTableShadowState = (frame: HTMLDivElement | null, scrollArea: HTMLDivElement | null) => {
  if (!frame || !scrollArea) {
    return;
  }

  const maxScrollLeft = scrollArea.scrollWidth - scrollArea.clientWidth;
  const hasHorizontalOverflow = maxScrollLeft > TABLE_SHADOW_THRESHOLD;
  const showLeftShadow = hasHorizontalOverflow && scrollArea.scrollLeft > TABLE_SHADOW_THRESHOLD;
  const showRightShadow = hasHorizontalOverflow && scrollArea.scrollLeft < maxScrollLeft - TABLE_SHADOW_THRESHOLD;

  frame.toggleAttribute('data-overflow-left', showLeftShadow);
  frame.toggleAttribute('data-overflow-right', showRightShadow);
};

export const MarkdownTableFrame: FC<MarkdownTableFrameProps> = React.memo(({ children, ...tableProps }) => {
  const frameRef = useRef<HTMLDivElement>(null);
  const scrollAreaRef = useRef<HTMLDivElement>(null);
  const tableRef = useRef<HTMLTableElement>(null);
  const [isCopied, setIsCopied] = useState(false);

  const updateShadowState = useCallback(() => {
    updateTableShadowState(frameRef.current, scrollAreaRef.current);
  }, []);

  useEffect(() => {
    const frame = frameRef.current;
    const scrollArea = scrollAreaRef.current;
    if (!frame || !scrollArea) {
      return;
    }

    let frameId: number | null = null;
    const scheduleUpdate = () => {
      if (frameId !== null) {
        return;
      }

      frameId = window.requestAnimationFrame(() => {
        frameId = null;
        updateShadowState();
      });
    };

    const resizeObserver = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(scheduleUpdate) : null;
    scheduleUpdate();
    scrollArea.addEventListener('scroll', scheduleUpdate, { passive: true });
    window.addEventListener('resize', scheduleUpdate);
    resizeObserver?.observe(scrollArea);
    if (tableRef.current) {
      resizeObserver?.observe(tableRef.current);
    }

    return () => {
      scrollArea.removeEventListener('scroll', scheduleUpdate);
      window.removeEventListener('resize', scheduleUpdate);
      resizeObserver?.disconnect();
      if (frameId !== null) {
        window.cancelAnimationFrame(frameId);
      }
    };
  }, [updateShadowState]);

  const handleCopy = async () => {
    const rows = getTableRows(tableRef.current);
    if (!rows.length) {
      return;
    }

    await copyText(rows.map((row) => row.join('\t')).join('\n'));
    setIsCopied(true);
    setTimeout(() => setIsCopied(false), 2000);
  };

  const handleDownload = () => {
    const rows = getTableRows(tableRef.current);
    if (!rows.length) {
      return;
    }

    const csv = rows.map((row) => row.map(escapeCsvCell).join(',')).join('\n');
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'markdown-table.csv';
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  };

  const CopyIcon = isCopied ? Check : Copy;

  return (
    <div ref={frameRef} className={styles.markdownTableFrame}>
      <FloatingActionGroup
        aria-label="Действия с таблицей"
        className={styles.markdownTableActions}
        role="group"
      >
        <Tooltip content={isCopied ? 'Скопировано!' : 'Скопировать таблицу'} position="top">
          <button
            type="button"
            className={styles.markdownTableActionButton}
            onClick={handleCopy}
            aria-label={isCopied ? 'Скопировано' : 'Скопировать таблицу'}
            aria-live="polite"
          >
            <CopyIcon size={16} strokeWidth={1.8} aria-hidden="true" />
          </button>
        </Tooltip>
        <Tooltip content="Скачать CSV" position="top">
          <button
            type="button"
            className={styles.markdownTableActionButton}
            onClick={handleDownload}
            aria-label="Скачать CSV"
          >
            <Download size={16} strokeWidth={1.8} aria-hidden="true" />
          </button>
        </Tooltip>
      </FloatingActionGroup>
      <div
        ref={scrollAreaRef}
        className={styles.markdownTableScroll}
      >
        <table {...tableProps} ref={tableRef}>
          {children}
        </table>
      </div>
    </div>
  );
});
