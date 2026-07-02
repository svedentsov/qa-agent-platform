import React, { FC, memo, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import toast from 'react-hot-toast';
import {
  AlertTriangle,
  Check,
  Code2,
  CodeXml,
  Copy,
  Download,
  Edit3,
  Play,
  Upload,
  X,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import { useThemeStore } from '../../../state/useThemeStore';
import styles from './MermaidDiagram.module.css';

interface MermaidDiagramProps {
  chart: string;
  className?: string;
  editable?: boolean;
  onChartChange?: (chart: string) => void;
}

let mermaidRenderCounter = 0;
const MERMAID_RENDER_ERROR_MESSAGE = 'Не удалось отрисовать Mermaid-диаграмму. Проверьте синтаксис блока.';

function getMermaidThemeVariables(colorMode: 'light' | 'dark') {
  if (colorMode === 'dark') {
    return {
      background: '#2b2b2b',
      edgeLabelBackground: '#2b2b2b',
      lineColor: '#c7c7c7',
      mainBkg: '#2b2b2b',
      nodeBorder: '#7a7a7a',
      primaryBorderColor: '#7a7a7a',
      primaryColor: '#2b2b2b',
      primaryTextColor: '#ececec',
      secondaryColor: '#333333',
      tertiaryColor: '#2b2b2b',
    };
  }

  return {
    background: '#f7f7f8',
    edgeLabelBackground: '#f7f7f8',
    lineColor: '#555555',
    mainBkg: '#f7f7f8',
    nodeBorder: '#c7c7c7',
    primaryBorderColor: '#c7c7c7',
    primaryColor: '#f7f7f8',
    primaryTextColor: '#0d0d0d',
    secondaryColor: '#f7f7f8',
    tertiaryColor: '#f7f7f8',
  };
}

async function renderMermaidSvg(
  chart: string,
  colorMode: 'light' | 'dark',
  htmlLabels = true,
): Promise<string> {
  const { default: mermaid } = await import('mermaid');

  mermaid.initialize({
    startOnLoad: false,
    securityLevel: 'strict',
    theme: colorMode === 'dark' ? 'dark' : 'default',
    themeVariables: getMermaidThemeVariables(colorMode),
    fontFamily: 'ui-sans-serif, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif',
    flowchart: {
      htmlLabels,
      useMaxWidth: true,
    },
    sequence: {
      useMaxWidth: true,
    },
  });

  await mermaid.parse(chart, { suppressErrors: false });

  const renderId = `mermaid-${Date.now()}-${mermaidRenderCounter += 1}`;
  const result = await mermaid.render(renderId, chart);
  if (isMermaidErrorSvg(result.svg)) {
    throw new Error(extractMermaidErrorSvgText(result.svg));
  }

  return result.svg;
}

function isMermaidErrorSvg(svg: string): boolean {
  const normalized = svg.toLowerCase();
  return normalized.includes('class="error-text"')
    || (normalized.includes('syntax error in text') && normalized.includes('mermaid version'));
}

function extractMermaidErrorSvgText(svg: string): string {
  if (typeof DOMParser === 'undefined') {
    return MERMAID_RENDER_ERROR_MESSAGE;
  }

  try {
    const document = new DOMParser().parseFromString(svg, 'image/svg+xml');
    const errorText = Array.from(document.querySelectorAll('.error-text'))
      .map(node => node.textContent?.trim())
      .filter(Boolean)
      .join('\n');
    return errorText || MERMAID_RENDER_ERROR_MESSAGE;
  } catch {
    return MERMAID_RENDER_ERROR_MESSAGE;
  }
}

function formatMermaidError(error: unknown): string {
  const rawMessage = error instanceof Error
    ? error.message
    : String(error || '');
  if (/syntax error in text|mermaid version|parse error|lexical error|diagram error|no diagram type/i.test(rawMessage)) {
    return MERMAID_RENDER_ERROR_MESSAGE;
  }

  if (error instanceof Error) {
    return error.message;
  }

  if (rawMessage) {
    return rawMessage;
  }

  return MERMAID_RENDER_ERROR_MESSAGE;
}

function downloadBlob(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fileName;
  document.body.append(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

function parseSvgNumber(value: string | null): number {
  const parsed = Number.parseFloat(value || '');
  return Number.isFinite(parsed) && parsed > 0 ? parsed : 0;
}

function prepareSvgForPng(svg: string): { height: number; markup: string; width: number } {
  const parser = new DOMParser();
  const svgDocument = parser.parseFromString(svg, 'image/svg+xml');
  const svgElement = svgDocument.querySelector('svg');

  if (!svgElement) {
    throw new Error('SVG element is missing.');
  }

  const viewBox = svgElement
    .getAttribute('viewBox')
    ?.split(/\s+/)
    .map(Number)
    .filter(Number.isFinite);
  const width = Math.ceil(parseSvgNumber(svgElement.getAttribute('width')) || (viewBox && viewBox[2]) || 900);
  const height = Math.ceil(parseSvgNumber(svgElement.getAttribute('height')) || (viewBox && viewBox[3]) || 600);
  const existingStyle = svgElement.getAttribute('style') || '';

  svgElement.setAttribute('xmlns', 'http://www.w3.org/2000/svg');
  svgElement.setAttribute('width', String(width));
  svgElement.setAttribute('height', String(height));
  svgElement.setAttribute('style', `${existingStyle};background:#f7f7f8;`);

  return {
    height,
    markup: new XMLSerializer().serializeToString(svgElement),
    width,
  };
}

async function svgToPng(svg: string): Promise<Blob> {
  const { height, markup, width } = prepareSvgForPng(svg);
  const scale = Math.max(1, Math.min(3, window.devicePixelRatio || 1));
  const canvas = document.createElement('canvas');
  canvas.width = Math.ceil(width * scale);
  canvas.height = Math.ceil(height * scale);
  const context = canvas.getContext('2d');

  if (!context) {
    throw new Error('Canvas is not available.');
  }

  context.scale(scale, scale);
  context.fillStyle = '#f7f7f8';
  context.fillRect(0, 0, width, height);

  const { Canvg } = await import('canvg');
  const renderer = Canvg.fromString(context, markup, {
    DOMParser,
    fetch,
    window,
  });

  await renderer.render({
    ignoreAnimation: true,
    ignoreClear: true,
    ignoreMouse: true,
    scaleHeight: height,
    scaleWidth: width,
  });

  return await new Promise<Blob>((resolve, reject) => {
    try {
      canvas.toBlob((blob) => {
        if (blob) {
          resolve(blob);
        } else {
          reject(new Error('PNG export failed.'));
        }
      }, 'image/png');
    } catch (error) {
      reject(error);
    }
  });
}

function getScrollableAncestor(element: HTMLElement): HTMLElement {
  let parent = element.parentElement;

  while (parent) {
    const { overflowY } = window.getComputedStyle(parent);
    const canScroll = ['auto', 'scroll', 'overlay'].includes(overflowY)
      && parent.scrollHeight > parent.clientHeight;

    if (canScroll) {
      return parent;
    }

    parent = parent.parentElement;
  }

  return (document.scrollingElement || document.documentElement) as HTMLElement;
}

const IconButton: FC<{
  label: string;
  onClick: () => void;
  children: React.ReactNode;
  disabled?: boolean;
}> = ({ label, onClick, children, disabled = false }) => (
  <button
    type="button"
    className={styles.iconButton}
    onClick={onClick}
    disabled={disabled}
    title={label}
    aria-label={label}
  >
    {children}
  </button>
);

export const MermaidDiagram: FC<MermaidDiagramProps> = memo(({
  chart,
  className,
  editable = false,
  onChartChange,
}) => {
  const colorMode = useThemeStore((state) => state.colorMode);
  const [viewMode, setViewMode] = useState<'preview' | 'code'>('preview');
  const [svg, setSvg] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [isCopied, setIsCopied] = useState(false);
  const [zoom, setZoom] = useState(1);
  const [isEditorOpen, setIsEditorOpen] = useState(false);
  const [editorShowCode, setEditorShowCode] = useState(true);
  const [isPreviewPanning, setIsPreviewPanning] = useState(false);
  const [draftChart, setDraftChart] = useState(chart.trim());
  const previewStageRef = useRef<HTMLDivElement | null>(null);
  const previewPanViewportRef = useRef<HTMLDivElement | null>(null);
  const previewPanStateRef = useRef({
    isDragging: false,
    pointerId: -1,
    scrollLeft: 0,
    scrollTop: 0,
    startX: 0,
    startY: 0,
  });

  const normalizedChart = useMemo(() => draftChart.trim(), [draftChart]);

  useEffect(() => {
    setDraftChart(chart.trim());
  }, [chart]);

  useEffect(() => {
    const panViewport = previewPanViewportRef.current;

    if (!panViewport) {
      return;
    }

    previewPanStateRef.current.isDragging = false;
    setIsPreviewPanning(false);

    window.requestAnimationFrame(() => {
      if (zoom <= 1) {
        panViewport.scrollLeft = 0;
        panViewport.scrollTop = 0;
        return;
      }

      panViewport.scrollLeft = Math.max(0, (panViewport.scrollWidth - panViewport.clientWidth) / 2);
      panViewport.scrollTop = Math.max(0, (panViewport.scrollHeight - panViewport.clientHeight) / 2);
    });
  }, [zoom]);

  useEffect(() => {
    let isCancelled = false;

    if (!normalizedChart) {
      setSvg('');
      setError(null);
      return () => {
        isCancelled = true;
      };
    }

    const renderDiagram = async () => {
      try {
        const renderedSvg = await renderMermaidSvg(normalizedChart, colorMode);

        if (!isCancelled) {
          setSvg(renderedSvg);
          setError(null);
        }
      } catch (renderError) {
        if (!isCancelled) {
          setSvg('');
          setError(formatMermaidError(renderError));
        }
      }
    };

    renderDiagram();

    return () => {
      isCancelled = true;
    };
  }, [colorMode, normalizedChart]);

  const updateDraftChart = useCallback((nextChart: string) => {
    setDraftChart(nextChart);
    onChartChange?.(nextChart);
  }, [onChartChange]);

  const copyChart = useCallback(() => {
    navigator.clipboard.writeText(normalizedChart).then(() => {
      setIsCopied(true);
      toast.success('Mermaid код скопирован!');
      setTimeout(() => setIsCopied(false), 2000);
    }, () => {
      toast.error('Не удалось скопировать Mermaid код.');
    });
  }, [normalizedChart]);

  const downloadPng = useCallback(() => {
    if (!svg) {
      toast.error('Диаграмма ещё не готова для скачивания.');
      return;
    }

    renderMermaidSvg(normalizedChart, colorMode, false).then((exportSvg) => svgToPng(exportSvg)).then((pngBlob) => {
      downloadBlob(pngBlob, 'mermaid-diagram.png');
    }).catch((pngError) => {
      // Keep a console breadcrumb for browser-only export failures.
      console.error('Не удалось экспортировать Mermaid PNG', pngError);
      toast.error('Не удалось скачать PNG.');
    });
  }, [colorMode, normalizedChart, svg]);

  const shareDiagram = useCallback(() => {
    const sharePayload = {
      text: normalizedChart,
      title: 'Mermaid',
    };

    if (navigator.share) {
      navigator.share(sharePayload).catch(() => undefined);
      return;
    }

    copyChart();
  }, [copyChart, normalizedChart]);

  const increaseZoom = useCallback(() => {
    setZoom((current) => Math.min(2, current + 0.25));
  }, []);

  const decreaseZoom = useCallback(() => {
    setZoom((current) => Math.max(1, current - 0.25));
  }, []);

  const beginPreviewPan = useCallback((event: React.PointerEvent<HTMLDivElement>) => {
    if (zoom <= 1 || event.button !== 0) {
      return;
    }

    const target = event.target;

    if (target instanceof Element && target.closest('button, a, textarea')) {
      return;
    }

    const stage = event.currentTarget;
    previewPanStateRef.current = {
      isDragging: true,
      pointerId: event.pointerId,
      scrollLeft: stage.scrollLeft,
      scrollTop: stage.scrollTop,
      startX: event.clientX,
      startY: event.clientY,
    };
    stage.setPointerCapture(event.pointerId);
    setIsPreviewPanning(true);
    event.preventDefault();
  }, [zoom]);

  const movePreviewPan = useCallback((event: React.PointerEvent<HTMLDivElement>) => {
    const panState = previewPanStateRef.current;

    if (!panState.isDragging || panState.pointerId !== event.pointerId) {
      return;
    }

    const stage = event.currentTarget;
    stage.scrollLeft = panState.scrollLeft - (event.clientX - panState.startX);
    stage.scrollTop = panState.scrollTop - (event.clientY - panState.startY);
    event.preventDefault();
  }, []);

  const handlePreviewWheel = useCallback((event: React.WheelEvent<HTMLDivElement>) => {
    if (event.ctrlKey) {
      return;
    }

    const scroller = getScrollableAncestor(event.currentTarget);
    scroller.scrollBy({
      behavior: 'auto',
      left: event.deltaX,
      top: event.deltaY,
    });
    event.preventDefault();
  }, []);

  const endPreviewPan = useCallback((event: React.PointerEvent<HTMLDivElement>) => {
    const panState = previewPanStateRef.current;

    if (panState.pointerId !== event.pointerId) {
      return;
    }

    previewPanStateRef.current.isDragging = false;
    previewPanStateRef.current.pointerId = -1;
    setIsPreviewPanning(false);

    if (event.currentTarget.hasPointerCapture(event.pointerId)) {
      event.currentTarget.releasePointerCapture(event.pointerId);
    }
  }, []);

  const renderDiagramSurface = (isEditor = false) => (
    <>
      {!normalizedChart && <div className={styles.emptyState}>Пустая Mermaid диаграмма</div>}
      {normalizedChart && !svg && !error && <div className={styles.loadingState}>Рендеринг диаграммы...</div>}
      {error && (
        <div className={styles.errorState} role="alert">
          <AlertTriangle size={16} aria-hidden="true" />
          <span className={styles.errorText}>{error}</span>
        </div>
      )}
      {svg && !error && (
        <div
          className={styles.diagramPanSurface}
          style={{
            minHeight: isEditor ? `${zoom * 100}%` : `${zoom * 100}%`,
            minWidth: `${zoom * 100}%`,
            '--mermaid-diagram-zoom': zoom,
          } as React.CSSProperties}
        >
          <div
            className={styles.diagramViewport}
            style={{
              transform: `scale(${zoom})`,
            }}
            dangerouslySetInnerHTML={{ __html: svg }}
          />
        </div>
      )}
    </>
  );

  const CopyIcon = isCopied ? Check : Copy;
  const editor = isEditorOpen ? createPortal(
    <div className={styles.editorOverlay} role="dialog" aria-label="Редактор блоков кода">
      <div className={styles.editorTopbar}>
        <div className={styles.editorTopbarLeft}>
          <IconButton label="Закрыть" onClick={() => setIsEditorOpen(false)}>
            <X size={20} />
          </IconButton>
          <button
            type="button"
            className={styles.topbarTextButton}
            onClick={() => setEditorShowCode((current) => !current)}
            aria-pressed={editorShowCode}
          >
            <Code2 size={16} />
            {editorShowCode ? 'Скрыть код' : 'Показать код'}
          </button>
        </div>
        <div className={styles.editorTopbarRight}>
          <IconButton label="Копировать" onClick={copyChart}>
            <CopyIcon size={18} />
          </IconButton>
          <IconButton label="Скачать PNG" onClick={downloadPng} disabled={!svg}>
            <Download size={18} />
          </IconButton>
          <button type="button" className={styles.topbarTextButton} onClick={shareDiagram}>
            <Upload size={16} />
            Поделиться
          </button>
        </div>
      </div>
      <div className={`${styles.editorBody} ${!editorShowCode ? styles.editorBodyCodeHidden : ''}`}>
        {editorShowCode && (
          <div className={styles.editorCodePane}>
            <textarea
              className={styles.editorCodeTextarea}
              value={draftChart}
              onChange={(event) => updateDraftChart(event.target.value)}
              readOnly={!editable && !onChartChange}
              spellCheck={false}
            />
          </div>
        )}
        <div className={styles.editorCanvasPane}>
          <div className={styles.editorCanvas}>
            {renderDiagramSurface(true)}
            <div className={styles.editorZoomControls}>
              <button
                type="button"
                className={styles.editorZoomButton}
                onClick={increaseZoom}
                title="Увеличить масштаб"
                aria-label="Увеличить масштаб"
              >
                <ZoomIn size={18} />
              </button>
              <button
                type="button"
                className={styles.editorZoomButton}
                onClick={decreaseZoom}
                disabled={zoom <= 1}
                title="Уменьшить масштаб"
                aria-label="Уменьшить масштаб"
              >
                <ZoomOut size={18} />
              </button>
            </div>
          </div>
        </div>
      </div>
    </div>,
    document.body,
  ) : null;

  return (
      <div
      className={`${styles.mermaidWrapper} ${className || ''}`}
      contentEditable={false}
    >
      <div className={styles.mermaidHeader}>
        <div className={styles.headerLeft}>
          <CodeXml className={styles.headerIcon} size={14} aria-hidden="true" />
          <span>Mermaid</span>
        </div>
        <div className={styles.headerActions}>
          {viewMode === 'preview' ? (
            <IconButton label="Скачать PNG" onClick={downloadPng} disabled={!svg}>
              <Download size={18} />
            </IconButton>
          ) : (
            <IconButton label="Копировать" onClick={copyChart}>
              <CopyIcon size={18} />
            </IconButton>
          )}
          <IconButton label="Редактировать" onClick={() => setIsEditorOpen(true)}>
            <Edit3 size={18} />
          </IconButton>
          <div className={styles.viewToggle} role="group" aria-label="Переключить вид">
            <button
              type="button"
              className={`${styles.toggleButton} ${viewMode === 'code' ? styles.toggleButtonActive : ''}`}
              onClick={() => setViewMode('code')}
              title="Код"
              aria-label="Код"
              aria-pressed={viewMode === 'code'}
            >
              <Code2 size={16} />
            </button>
            <button
              type="button"
              className={`${styles.toggleButton} ${viewMode === 'preview' ? styles.toggleButtonActive : ''}`}
              onClick={() => setViewMode('preview')}
              title="Предварительный просмотр"
              aria-label="Предварительный просмотр"
              aria-pressed={viewMode === 'preview'}
            >
              <Play size={16} />
            </button>
          </div>
        </div>
      </div>

      {viewMode === 'code' ? (
        editable || onChartChange ? (
          <textarea
            className={styles.codeEditor}
            value={draftChart}
            onChange={(event) => updateDraftChart(event.target.value)}
            spellCheck={false}
          />
        ) : (
          <pre className={styles.codePanel}><code>{normalizedChart}</code></pre>
        )
      ) : (
        <div
          ref={previewStageRef}
          className={`${styles.previewStage} ${zoom > 1 ? styles.previewStagePannable : ''} ${isPreviewPanning ? styles.previewStagePanning : ''}`}
          onWheel={handlePreviewWheel}
        >
          <div
            ref={previewPanViewportRef}
            className={styles.previewPanViewport}
            onPointerDown={beginPreviewPan}
            onPointerMove={movePreviewPan}
            onPointerUp={endPreviewPan}
            onPointerCancel={endPreviewPan}
          >
            {renderDiagramSurface()}
          </div>
          <div className={styles.previewZoomControls}>
            <button
              type="button"
              className={styles.previewZoomButton}
              onClick={increaseZoom}
              title="Увеличить масштаб"
              aria-label="Увеличить масштаб"
            >
              <ZoomIn size={18} />
            </button>
            <button
              type="button"
              className={styles.previewZoomButton}
              onClick={decreaseZoom}
              disabled={zoom <= 1}
              title="Уменьшить масштаб"
              aria-label="Уменьшить масштаб"
            >
              <ZoomOut size={18} />
            </button>
          </div>
        </div>
      )}

      {editor}
    </div>
  );
});

export default MermaidDiagram;
