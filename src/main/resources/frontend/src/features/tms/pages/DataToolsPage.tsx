import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Bot,
  CheckCircle2,
  ClipboardCheck,
  Copy,
  Database,
  FileJson,
  History,
  Sparkles,
} from 'lucide-react';
import { usePageTitleStore } from '../../../state/usePageTitleStore';
import { RagTestDataGenerator } from '../components/RagTestDataGenerator';
import { PiiAnonymizer } from '../components/PiiAnonymizer';
import { ConversationalDataGenerator } from '../components/ConversationalDataGenerator';
import type { RagTestScenario } from '../api/ragTestDataApi';
import styles from './DataToolsPage.module.css';

type ToolTab = 'rag-generator' | 'pii-anonymizer' | 'test-data-generator';
type ResultKind = 'RAG' | 'PII' | 'DATASET';

interface ToolConfig {
  id: ToolTab;
  label: string;
  title: string;
  description: string;
  formats: string[];
}

interface DataToolHistoryItem {
  id: string;
  kind: ResultKind;
  title: string;
  details: string;
  timestamp: string;
}

const HISTORY_STORAGE_KEY = 'qa-agent-platform:data-tools-history';

const TOOLS: ToolConfig[] = [
  {
    id: 'rag-generator',
    label: 'RAG Test Data',
    title: 'Генератор RAG-сценариев',
    description: 'Создает сложные запросы и ожидаемое поведение для проверки качества RAG-систем.',
    formats: ['JSON', 'CSV'],
  },
  {
    id: 'pii-anonymizer',
    label: 'PII Anonymizer',
    title: 'Обезличивание PII',
    description: 'Находит персональные данные в тексте и маскирует их выбранным методом.',
    formats: ['Text', 'RU/EN'],
  },
  {
    id: 'test-data-generator',
    label: 'Data Generator',
    title: 'Чатовая генерация датасетов',
    description: 'Уточняет требования в диалоге, строит датасет и готовит его к экспорту.',
    formats: ['JSON', 'CSV', 'SQL'],
  },
];

const PRESETS = [
  {
    id: 'rag-regression',
    title: 'RAG regression pack',
    description: 'Пакет неоднозначных, шумных и out-of-domain запросов.',
    tab: 'rag-generator' as ToolTab,
  },
  {
    id: 'pii-smoke',
    title: 'PII smoke check',
    description: 'Быстрая проверка текста на email, телефон, паспорт и банковские данные.',
    tab: 'pii-anonymizer' as ToolTab,
  },
  {
    id: 'dataset-bootstrap',
    title: 'Dataset bootstrap',
    description: 'Чатовая подготовка набора данных для data-driven тестов.',
    tab: 'test-data-generator' as ToolTab,
  },
];

const loadHistory = (): DataToolHistoryItem[] => {
  try {
    const raw = window.localStorage.getItem(HISTORY_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.slice(0, 8) : [];
  } catch {
    return [];
  }
};

export const DataToolsPage: React.FC = () => {
  const [activeTab, setActiveTab] = useState<ToolTab>('rag-generator');
  const [history, setHistory] = useState<DataToolHistoryItem[]>(() => loadHistory());
  const [isSummaryCopied, setIsSummaryCopied] = useState(false);
  const setTitle = usePageTitleStore(state => state.setTitle);

  const activeTool = useMemo(
    () => TOOLS.find(tool => tool.id === activeTab) ?? TOOLS[0],
    [activeTab],
  );

  useEffect(() => {
    setTitle(activeTool.title);
    return () => setTitle(null);
  }, [activeTool.title, setTitle]);

  useEffect(() => {
    window.localStorage.setItem(HISTORY_STORAGE_KEY, JSON.stringify(history));
  }, [history]);

  const addHistoryItem = useCallback((item: Omit<DataToolHistoryItem, 'id' | 'timestamp'>) => {
    setHistory(prev => [
      {
        ...item,
        id: `${item.kind}-${Date.now()}`,
        timestamp: new Date().toISOString(),
      },
      ...prev,
    ].slice(0, 8));
  }, []);

  const handleScenariosGenerated = useCallback((scenarios: RagTestScenario[]) => {
    addHistoryItem({
      kind: 'RAG',
      title: 'Сгенерированы RAG-сценарии',
      details: `${scenarios.length} сценариев, типы: ${Array.from(new Set(scenarios.map(item => item.type))).join(', ') || 'смешанные'}`,
    });
  }, [addHistoryItem]);

  const handleAnonymized = useCallback((result: string) => {
    addHistoryItem({
      kind: 'PII',
      title: 'Текст обезличен',
      details: `${result.length} символов в результирующем тексте`,
    });
  }, [addHistoryItem]);

  const handleDataGenerated = useCallback((data: Record<string, unknown>[]) => {
    const columns = data[0] ? Object.keys(data[0]).length : 0;
    addHistoryItem({
      kind: 'DATASET',
      title: 'Датасет готов',
      details: `${data.length} записей, ${columns} полей`,
    });
  }, [addHistoryItem]);

  const summaryText = useMemo(() => {
    const lastRun = history[0];
    return [
      `Инструменты данных: ${activeTool.title}`,
      activeTool.description,
      `Форматы: ${activeTool.formats.join(', ')}`,
      lastRun ? `Последний результат: ${lastRun.title} (${lastRun.details})` : 'Последний результат: пока нет запусков',
    ].join('\n');
  }, [activeTool, history]);

  const copySummaryFallback = useCallback(() => {
    const fallback = document.createElement('textarea');
    fallback.value = summaryText;
    fallback.setAttribute('readonly', 'true');
    fallback.style.position = 'fixed';
    fallback.style.left = '-9999px';
    document.body.appendChild(fallback);
    fallback.select();
    const copied = document.execCommand('copy');
    document.body.removeChild(fallback);
    return copied;
  }, [summaryText]);

  const copySummary = async () => {
    let copied = false;
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(summaryText);
        copied = true;
      } else {
        copied = copySummaryFallback();
      }
    } catch {
      copied = copySummaryFallback();
    }

    if (copied) {
      setIsSummaryCopied(true);
      window.setTimeout(() => setIsSummaryCopied(false), 1800);
    }
  };

  const renderWorkspace = () => {
    if (activeTab === 'test-data-generator') {
      return <ConversationalDataGenerator onDataGenerated={handleDataGenerated} />;
    }

    if (activeTab === 'pii-anonymizer') {
      return <PiiAnonymizer onAnonymized={handleAnonymized} />;
    }

    return <RagTestDataGenerator onScenariosGenerated={handleScenariosGenerated} />;
  };

  return (
    <div className={styles.page}>
      <header className={styles.pageHeader}>
        <div className={styles.titleBlock}>
          <div className={styles.eyebrow}>
            <Database size={16} />
            Центр инструментов данных
          </div>
          <h1 className={styles.pageTitle}>Инструменты работы с данными</h1>
          <p className={styles.pageSubtitle}>
            Генерация RAG-сценариев, обезличивание PII и подготовка датасетов в одном рабочем пространстве.
          </p>
        </div>

        <div className={styles.headerActions}>
          <button className={styles.secondaryButton} type="button" onClick={copySummary}>
            {isSummaryCopied ? <CheckCircle2 size={16} /> : <Copy size={16} />}
            {isSummaryCopied ? 'Сводка скопирована' : 'Скопировать сводку'}
          </button>
        </div>
      </header>

      <div className={styles.layout}>
        <section className={styles.workspace} aria-label={activeTool.title}>
          <div className={styles.workspaceHeader}>
            <div>
              <h2>{activeTool.title}</h2>
              <p>{activeTool.description}</p>
            </div>
            <div className={styles.formatPills}>
              {activeTool.formats.map(format => (
                <span key={format}>{format}</span>
              ))}
            </div>
          </div>

          {renderWorkspace()}
        </section>

        <aside className={styles.sideRail} aria-label="Сводка раздела">
          <section className={styles.panel}>
            <div className={styles.panelHeader}>
              <Sparkles size={17} />
              <h3>Быстрый старт</h3>
            </div>
            <div className={styles.presetList}>
              {PRESETS.map(preset => (
                <button
                  key={preset.id}
                  type="button"
                  className={styles.presetCard}
                  onClick={() => setActiveTab(preset.tab)}
                >
                  <strong>{preset.title}</strong>
                  <span>{preset.description}</span>
                </button>
              ))}
            </div>
          </section>

          <section className={styles.panel}>
            <div className={styles.panelHeader}>
              <ClipboardCheck size={17} />
              <h3>Активный инструмент</h3>
            </div>
            <dl className={styles.summaryList}>
              <div>
                <dt>Назначение</dt>
                <dd>{activeTool.description}</dd>
              </div>
              <div>
                <dt>Форматы</dt>
                <dd>{activeTool.formats.join(', ')}</dd>
              </div>
              <div>
                <dt>Статус</dt>
                <dd>Готов к запуску</dd>
              </div>
            </dl>
          </section>

          <section className={styles.panel}>
            <div className={styles.panelHeader}>
              <History size={17} />
              <h3>История</h3>
            </div>
            {history.length > 0 ? (
              <div className={styles.historyList}>
                {history.map(item => (
                  <article key={item.id} className={styles.historyItem}>
                    <div className={styles.historyTopLine}>
                      <span className={styles.historyKind}>{item.kind}</span>
                      <time dateTime={item.timestamp}>
                        {new Date(item.timestamp).toLocaleString('ru-RU', {
                          day: '2-digit',
                          month: '2-digit',
                          hour: '2-digit',
                          minute: '2-digit',
                        })}
                      </time>
                    </div>
                    <strong>{item.title}</strong>
                    <p>{item.details}</p>
                  </article>
                ))}
              </div>
            ) : (
              <div className={styles.emptyHistory}>
                <FileJson size={18} />
                <span>После первого успешного запуска здесь появится краткая история результатов.</span>
              </div>
            )}
          </section>

          <section className={styles.panel}>
            <div className={styles.panelHeader}>
              <Bot size={17} />
              <h3>Контур качества</h3>
            </div>
            <p className={styles.railText}>
              Все результаты остаются в рабочем контексте раздела: можно сверить последний запуск, формат экспорта и
              активный инструмент без переключения страниц.
            </p>
          </section>
        </aside>
      </div>
    </div>
  );
};

export default DataToolsPage;
