/* Shared exact-text viewer, inherited paper/graphite Operate surface.
 * Only display preferences enter local storage.
 */
import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { WrapText } from 'lucide-react';
import { Button } from '../../components/elements';
import { ViewModeToggle } from '../../components/table-toolbar';
import { cspClassName } from '../../security/cspDynamicStyles';
import { llmPromptMarkdown } from './pushQualityLlmPromptMarkdown';
import styles from './PushLlmExchangeViewer.module.css';

type PayloadViewMode = 'pretty' | 'raw';
type LlmPayloadKind = 'request' | 'response';

type LlmPayloadPreference = {
  viewMode: PayloadViewMode;
  wrapLines: boolean;
};

type LlmPayloadPreferences = Record<LlmPayloadKind, LlmPayloadPreference>;

const LLM_PAYLOAD_PREFERENCES_STORAGE_KEY =
  'push-quality-row-llm-payload-preferences-v1';
const DEFAULT_LLM_PAYLOAD_PREFERENCES: LlmPayloadPreferences = {
  request: { viewMode: 'pretty', wrapLines: false },
  response: { viewMode: 'pretty', wrapLines: false },
};

const storedLlmPayloadPreferences = (): LlmPayloadPreferences => {
  if (typeof window === 'undefined') return DEFAULT_LLM_PAYLOAD_PREFERENCES;
  try {
    const parsed = JSON.parse(
      window.localStorage.getItem(LLM_PAYLOAD_PREFERENCES_STORAGE_KEY) ?? '{}',
    ) as Partial<Record<LlmPayloadKind, Partial<LlmPayloadPreference>>>;
    const normalize = (kind: LlmPayloadKind): LlmPayloadPreference => ({
      viewMode: parsed?.[kind]?.viewMode === 'raw' ? 'raw' : 'pretty',
      wrapLines: parsed?.[kind]?.wrapLines === true,
    });
    return {
      request: normalize('request'),
      response: normalize('response'),
    };
  } catch {
    return DEFAULT_LLM_PAYLOAD_PREFERENCES;
  }
};

const storeLlmPayloadPreference = (
  kind: LlmPayloadKind,
  update: Partial<LlmPayloadPreference>,
): void => {
  if (typeof window === 'undefined') return;
  try {
    const current = storedLlmPayloadPreferences();
    window.localStorage.setItem(
      LLM_PAYLOAD_PREFERENCES_STORAGE_KEY,
      JSON.stringify({
        ...current,
        [kind]: { ...current[kind], ...update },
      }),
    );
  } catch {
    // The viewer remains usable when storage is unavailable.
  }
};

const rawPayloadText = (value: unknown): string => {
  if (typeof value === 'string') return value;
  try {
    return JSON.stringify(value ?? null) ?? '';
  } catch {
    return String(value ?? '');
  }
};

const TRANSCRIPT_ROLE_LABELS: Record<string, string> = {
  system: 'СИСТЕМНАЯ ИНСТРУКЦИЯ',
  user: 'СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ',
  assistant: 'ОТВЕТ АССИСТЕНТА',
  tool: 'РЕЗУЛЬТАТ ИНСТРУМЕНТА',
};

const prettyTranscriptText = (value: string): string | null => {
  const markers = Array.from(
    value.matchAll(/^\[(system|user|assistant|tool)\][ \t]*/gim),
  );
  if (markers.length === 0) return null;

  return markers.map((marker, index) => {
    const role = marker[1]?.toLowerCase() ?? '';
    const contentStart = (marker.index ?? 0) + marker[0].length;
    const contentEnd = markers[index + 1]?.index ?? value.length;
    const content = value.slice(contentStart, contentEnd).trim();
    return `${TRANSCRIPT_ROLE_LABELS[role] ?? role.toUpperCase()}\n${content}`;
  }).join('\n\n');
};

const prettyPayloadText = (value: unknown): string => {
  try {
    const parsed = typeof value === 'string' ? JSON.parse(value) : value;
    return JSON.stringify(parsed ?? null, null, 2) ?? '';
  } catch {
    if (typeof value === 'string') {
      return prettyTranscriptText(value) ?? value;
    }
    return rawPayloadText(value);
  }
};
const LlmPayloadViewer: React.FC<{
  kind: LlmPayloadKind; title: string; value: unknown;
  available: boolean; unavailableMessage: string;
  onTitleClick?: () => void; titleExpanded?: boolean;
}> = ({
  kind, title, value, available, unavailableMessage, onTitleClick, titleExpanded,
}) => {
  const initialPreference = useMemo(
    () => storedLlmPayloadPreferences()[kind],
    [kind],
  );
  const [viewMode, setViewMode] = useState<PayloadViewMode>(
    initialPreference.viewMode,
  );
  const [wrapLines, setWrapLines] = useState(initialPreference.wrapLines);
  const rawText = useMemo(() => rawPayloadText(value), [value]);
  // Bound Markdown AST / numbered-line DOM work without silently truncating raw text.
  const largePayload = rawText.length > 65_536 || rawText.split('\n', 2001).length > 2000;
  const payloadText = useMemo(() => viewMode === 'pretty' && !largePayload
    ? prettyPayloadText(value) : rawText, [viewMode, largePayload, value, rawText]);
  const payloadLines = largePayload ? [] : payloadText.split('\n');
  const formattedViewLabel = kind === 'request'
    ? 'С форматированием (Markdown)'
    : 'С форматированием';
  const formattedViewActionLabel = kind === 'request'
    ? 'форматированный текст (Markdown)'
    : 'форматированный текст';
  const changeViewMode = (nextViewMode: PayloadViewMode) => {
    setViewMode(nextViewMode);
    storeLlmPayloadPreference(kind, { viewMode: nextViewMode });
  };
  const toggleWrapLines = () => {
    setWrapLines((current) => {
      const next = !current;
      storeLlmPayloadPreference(kind, { wrapLines: next });
      return next;
    });
  };
  return (
    <section className={styles.llmPayloadPanel}>
      <div className={styles.llmPayloadHeading}>
        <h3>{onTitleClick ? (
          <Button
            type="button" variant="link" size="small"
            className={styles.llmPayloadTitleButton}
            data-push-row-llm-request-details-trigger="true"
            aria-label={`${title}: открыть инструкцию проверки`}
            aria-haspopup="dialog" aria-expanded={titleExpanded}
            title="Открыть инструкцию проверки" onClick={onTitleClick}
          >{title}</Button>
        ) : title}</h3>
        {available && (
          <div className={styles.payloadHeadingActions}>
            <Button
              appearance={wrapLines ? 'secondary' : 'subtle'}
              size="small"
              data-button-height="auto"
              aria-pressed={wrapLines}
              aria-label={`${wrapLines ? 'Выключить' : 'Включить'} перенос строк: ${title}`}
              title={`${wrapLines ? 'Выключить' : 'Включить'} перенос строк`}
              onClick={toggleWrapLines}
            >
              <WrapText size={16} aria-hidden="true" />
            </Button>
            <ViewModeToggle
              data-button-height="auto"
              value={viewMode === 'pretty' ? 'list' : 'grid'}
              onChange={mode => changeViewMode(mode === 'list' ? 'pretty' : 'raw')}
              listLabel={formattedViewLabel}
              gridLabel="Исходный текст"
              listActionLabel={formattedViewActionLabel}
              gridActionLabel="исходный текст"
              className={styles.payloadViewToggle}
            />
          </div>
        )}
        {available && largePayload && <p className={styles.largePayloadNote}>Большой текст показан целиком в исходном виде, без форматирования и номеров строк.</p>}
      </div>
      {available && kind === 'request' && viewMode === 'pretty' && !largePayload ? (
        <div
          role="region"
          tabIndex={0}
          aria-label={title}
          className={styles.payloadMarkdown}
          data-wrap-lines={wrapLines || undefined}
        >
          <ReactMarkdown remarkPlugins={[remarkGfm]} skipHtml components={{
            // Reading a stored prompt must not fetch a remote image or turn it into active HTML.
            img: ({ alt }) => <span>{alt ? `[Изображение: ${alt}]` : '[Изображение]'}</span>,
            a: ({ children }) => <span>{children}</span>,
          }}>
            {llmPromptMarkdown(value)}
          </ReactMarkdown>
        </div>
      ) : available ? (
        <pre
          role="region"
          aria-description={largePayload ? 'Большой текст показан в исходном виде без форматирования и номеров строк.' : undefined}
          tabIndex={0}
          aria-label={title}
          data-wrap-lines={wrapLines || undefined}
        >
          <code className={largePayload ? styles.largePayloadCode : styles.payloadCode}>
            {largePayload ? payloadText : payloadLines.map((line, index) => (
              <React.Fragment key={`${index}-${line}`}>
                <span className={styles.payloadLine} data-payload-line="true">
                  {line}
                </span>
                {index < payloadLines.length - 1 ? '\n' : null}
              </React.Fragment>
            ))}
          </code>
        </pre>
      ) : (
        <p className={styles.emptyCopy}>{unavailableMessage}</p>
      )}
    </section>
  );
};

const LLM_PAYLOAD_SPLIT_DEFAULT_PERCENT = 50;
const LLM_PAYLOAD_SPLIT_MIN_PERCENT = 25;
const LLM_PAYLOAD_SPLIT_MAX_PERCENT = 75;
const LLM_PAYLOAD_SPLIT_KEYBOARD_STEP = 5;
const LLM_PAYLOAD_SPLIT_STORAGE_KEY = 'push-quality-row-llm-payload-split-v1';

const clampLlmPayloadSplitPercent = (percent: number): number => (
  Math.min(
    LLM_PAYLOAD_SPLIT_MAX_PERCENT,
    Math.max(LLM_PAYLOAD_SPLIT_MIN_PERCENT, Math.round(percent)),
  )
);

const storedLlmPayloadSplitPercent = (): number => {
  if (typeof window === 'undefined') return LLM_PAYLOAD_SPLIT_DEFAULT_PERCENT;
  try {
    const stored = Number.parseInt(window.localStorage.getItem(LLM_PAYLOAD_SPLIT_STORAGE_KEY) ?? '', 10);
    return Number.isFinite(stored) ? clampLlmPayloadSplitPercent(stored) : LLM_PAYLOAD_SPLIT_DEFAULT_PERCENT;
  } catch { return LLM_PAYLOAD_SPLIT_DEFAULT_PERCENT; }
};


type Payload = { value: unknown; available: boolean; unavailableMessage: string; title?: string };
export type PushLlmExchangeViewerProps = {
  exchangeKey: string;
  request: Payload & { onTitleClick?: () => void; titleExpanded?: boolean };
  response: Payload;
  layout?: 'workspace' | 'history';
};

export function PushLlmExchangeViewer({ exchangeKey, request, response, layout = 'workspace' }: PushLlmExchangeViewerProps) {
  const [llmPayloadSplitPercent, setLlmPayloadSplitPercent] = useState(storedLlmPayloadSplitPercent);
  const llmPayloadListRef = useRef<HTMLDivElement>(null);
  const llmPayloadResizeSessionRef = useRef<{ pointerId: number; left: number; width: number; startPercent: number } | null>(null);
  useEffect(() => {
    try { window.localStorage.setItem(LLM_PAYLOAD_SPLIT_STORAGE_KEY, String(llmPayloadSplitPercent)); }
    catch { /* Storage is optional; never persist request or response bodies. */ }
  }, [llmPayloadSplitPercent]);
  useEffect(() => () => {
    if (llmPayloadResizeSessionRef.current) document.documentElement.classList.remove('push-row-llm-payload-resizing');
  }, []);
  const resetLlmPayloadSplit = useCallback(() => {
    setLlmPayloadSplitPercent(LLM_PAYLOAD_SPLIT_DEFAULT_PERCENT);
  }, []);

  const finishLlmPayloadResize = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
    cancelled: boolean,
  ) => {
    const session = llmPayloadResizeSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    llmPayloadResizeSessionRef.current = null;
    if (event.currentTarget.hasPointerCapture?.(event.pointerId)) {
      event.currentTarget.releasePointerCapture?.(event.pointerId);
    }
    if (cancelled) setLlmPayloadSplitPercent(session.startPercent);
    document.documentElement.classList.remove('push-row-llm-payload-resizing');
  }, []);

  const handleLlmPayloadResizePointerDown = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
  ) => {
    if (event.button !== 0 && event.button !== undefined) return;
    if (event.detail >= 2) {
      event.preventDefault();
      resetLlmPayloadSplit();
      return;
    }

    const bounds = llmPayloadListRef.current?.getBoundingClientRect();
    if (!bounds || bounds.width <= 0) return;
    event.preventDefault();
    llmPayloadResizeSessionRef.current = {
      pointerId: event.pointerId,
      left: bounds.left,
      width: bounds.width,
      startPercent: llmPayloadSplitPercent,
    };
    document.documentElement.classList.add('push-row-llm-payload-resizing');
    event.currentTarget.setPointerCapture?.(event.pointerId);
  }, [llmPayloadSplitPercent, resetLlmPayloadSplit]);

  const handleLlmPayloadResizePointerMove = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
  ) => {
    const session = llmPayloadResizeSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    if (event.buttons === 0) {
      finishLlmPayloadResize(event, false);
      return;
    }
    setLlmPayloadSplitPercent(clampLlmPayloadSplitPercent(
      ((event.clientX - session.left) / session.width) * 100,
    ));
  }, [finishLlmPayloadResize]);

  const handleLlmPayloadResizeKeyDown = useCallback((
    event: React.KeyboardEvent<HTMLDivElement>,
  ) => {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
    event.preventDefault();
    setLlmPayloadSplitPercent(current => {
      if (event.key === 'Home') return LLM_PAYLOAD_SPLIT_MIN_PERCENT;
      if (event.key === 'End') return LLM_PAYLOAD_SPLIT_MAX_PERCENT;
      const delta = event.key === 'ArrowLeft'
        ? -LLM_PAYLOAD_SPLIT_KEYBOARD_STEP
        : LLM_PAYLOAD_SPLIT_KEYBOARD_STEP;
      return clampLlmPayloadSplitPercent(current + delta);
    });
  }, []);


  return <div className={styles.viewer} data-layout={layout}>
    <div ref={llmPayloadListRef} className={cspClassName({
      '--push-row-llm-request-share': `${llmPayloadSplitPercent}%`,
    }, styles.llmPayloadList)}>
      <LlmPayloadViewer key={`${exchangeKey}:request`} kind="request" title="Запрос к языковой модели" {...request} />
      <div className={styles.llmPayloadResizeHandle} role="separator"
        aria-label="Изменить соотношение ширины запроса и ответа модели" aria-orientation="vertical"
        aria-valuemin={LLM_PAYLOAD_SPLIT_MIN_PERCENT} aria-valuemax={LLM_PAYLOAD_SPLIT_MAX_PERCENT}
        aria-valuenow={llmPayloadSplitPercent} aria-valuetext={`Запрос занимает ${llmPayloadSplitPercent}% ширины`}
        tabIndex={0} title="Потяните, используйте стрелки ← → или дважды нажмите для сброса"
        onPointerDown={handleLlmPayloadResizePointerDown} onPointerMove={handleLlmPayloadResizePointerMove}
        onPointerUp={event => finishLlmPayloadResize(event, false)} onPointerCancel={event => finishLlmPayloadResize(event, true)}
        onLostPointerCapture={event => finishLlmPayloadResize(event, false)}
        onKeyDown={handleLlmPayloadResizeKeyDown} onDoubleClick={resetLlmPayloadSplit} />
      <LlmPayloadViewer key={`${exchangeKey}:response`} kind="response" title="Ответ языковой модели" {...response} />
    </div>
  </div>;
}
