import React, { useState, useRef, useEffect, useCallback } from 'react';
import {
  createSession,
  sendMessage,
  generateDataset,
  getDataPreview,
  exportDataAsString,
  bindToTestCase,
  ConversationalSession,
  ChatResponse,
  ClarifyingQuestion,
  ExportFormat
} from '../api/conversationalDataApi';
import styles from './ConversationalDataGenerator.module.css';

interface Message {
  id: string;
  role: 'user' | 'assistant';
  content: string;
  understanding?: string;
  clarifyingQuestions?: ClarifyingQuestion[];
  dataPreview?: Record<string, unknown>[];
  readyForGeneration?: boolean;
  timestamp: Date;
}

interface ConversationalDataGeneratorProps {
  projectId?: string;
  testCaseId?: string;
  onDataGenerated?: (data: Record<string, unknown>[]) => void;
  onClose?: () => void;
}

export const ConversationalDataGenerator: React.FC<ConversationalDataGeneratorProps> = ({
  projectId,
  testCaseId,
  onDataGenerated,
  onClose
}) => {
  const [session, setSession] = useState<ConversationalSession | null>(null);
  const [messages, setMessages] = useState<Message[]>([]);
  const [inputValue, setInputValue] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [isGenerating, setIsGenerating] = useState(false);
  const [initError, setInitError] = useState<string | null>(null);
  const [generatedData, setGeneratedData] = useState<Record<string, unknown>[] | null>(null);
  const [recordCount, setRecordCount] = useState(100);
  const [showPreview, setShowPreview] = useState(false);
  const [exportFormat, setExportFormat] = useState<ExportFormat>('JSON');
  
  const messagesEndRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLTextAreaElement>(null);

  // Автоскролл к последнему сообщению
  const scrollToBottom = useCallback(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, []);

  useEffect(() => {
    scrollToBottom();
  }, [messages, scrollToBottom]);

  // Инициализация сессии
  useEffect(() => {
    const initSession = async () => {
      try {
        setIsLoading(true);
        setInitError(null);
        const newSession = await createSession(projectId);
        setSession(newSession);
        
        // Приветственное сообщение
        const welcomeMessage: Message = {
          id: 'welcome',
          role: 'assistant',
          content: 'Привет! Я помогу вам сгенерировать тестовые данные. Опишите, какие данные вам нужны: структура полей, типы данных, ограничения и количество записей.',
          timestamp: new Date()
        };
        setMessages([welcomeMessage]);
      } catch (error) {
        console.error('Ошибка создания сессии:', error);
        setInitError(error instanceof Error ? error.message : 'Не удалось создать сессию');
        
        // Показываем сообщение об ошибке в чате
        const errorMessage: Message = {
          id: 'init-error',
          role: 'assistant',
          content: '⚠️ Не удалось подключиться к серверу генерации данных. Проверьте, что бэкенд запущен и доступен.',
          timestamp: new Date()
        };
        setMessages([errorMessage]);
      } finally {
        setIsLoading(false);
      }
    };

    initSession();
  }, [projectId]);

  // Отправка сообщения
  const handleSendMessage = async () => {
    if (!inputValue.trim() || !session || isLoading) return;

    const userMessage: Message = {
      id: `user-${Date.now()}`,
      role: 'user',
      content: inputValue.trim(),
      timestamp: new Date()
    };

    setMessages(prev => [...prev, userMessage]);
    setInputValue('');
    setIsLoading(true);

    try {
      const response: ChatResponse = await sendMessage(session.sessionId, userMessage.content);
      
      const assistantMessage: Message = {
        id: `assistant-${Date.now()}`,
        role: 'assistant',
        content: response.message,
        understanding: response.understanding,
        clarifyingQuestions: response.clarifyingQuestions,
        dataPreview: response.dataPreview,
        readyForGeneration: response.readyForGeneration,
        timestamp: new Date()
      };

      setMessages(prev => [...prev, assistantMessage]);
      
      // Обновляем статус сессии
      if (response.readyForGeneration) {
        setSession(prev => prev ? { ...prev, readyForGeneration: true } : null);
      }
    } catch (error) {
      console.error('Ошибка отправки сообщения:', error);
      const errorMessage: Message = {
        id: `error-${Date.now()}`,
        role: 'assistant',
        content: 'Произошла ошибка при обработке запроса. Попробуйте ещё раз.',
        timestamp: new Date()
      };
      setMessages(prev => [...prev, errorMessage]);
    } finally {
      setIsLoading(false);
      inputRef.current?.focus();
    }
  };

  // Генерация данных
  const handleGenerate = async () => {
    if (!session || isGenerating) return;

    setIsGenerating(true);
    
    try {
      const response = await generateDataset(session.sessionId, recordCount);
      
      if (response.success && response.data) {
        setGeneratedData(response.data);
        setShowPreview(true);
        setSession(prev => prev ? { 
          ...prev, 
          status: 'COMPLETED',
          generatedCount: response.count 
        } : null);
        
        // Уведомляем родительский компонент
        onDataGenerated?.(response.data);
        
        const successMessage: Message = {
          id: `generated-${Date.now()}`,
          role: 'assistant',
          content: `Успешно сгенерировано ${response.count} записей! Вы можете просмотреть данные, экспортировать их или привязать к тест-кейсу.`,
          timestamp: new Date()
        };
        setMessages(prev => [...prev, successMessage]);
      } else {
        throw new Error(response.error || 'Ошибка генерации');
      }
    } catch (error) {
      console.error('Ошибка генерации данных:', error);
      const errorMessage: Message = {
        id: `error-${Date.now()}`,
        role: 'assistant',
        content: `Ошибка при генерации данных: ${error instanceof Error ? error.message : 'Неизвестная ошибка'}`,
        timestamp: new Date()
      };
      setMessages(prev => [...prev, errorMessage]);
    } finally {
      setIsGenerating(false);
    }
  };

  // Экспорт данных
  const handleExport = async (format: ExportFormat) => {
    if (!session) return;

    try {
      const data = await exportDataAsString(session.sessionId, format);
      
      // Создаём файл для скачивания
      const blob = new Blob([data], { type: 'text/plain' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `test-data-${session.sessionId}.${format.toLowerCase()}`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
    } catch (error) {
      console.error('Ошибка экспорта:', error);
    }
  };

  // Привязка к тест-кейсу
  const handleBindToTestCase = async () => {
    if (!session || !testCaseId) return;

    try {
      const binding = await bindToTestCase(session.sessionId, testCaseId);
      
      const successMessage: Message = {
        id: `bind-${Date.now()}`,
        role: 'assistant',
        content: `Данные успешно привязаны к тест-кейсу. ${binding.summary}`,
        timestamp: new Date()
      };
      setMessages(prev => [...prev, successMessage]);
    } catch (error) {
      console.error('Ошибка привязки:', error);
    }
  };

  // Обработка Enter
  const handleKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSendMessage();
    }
  };

  // Рендер сообщения
  const renderMessage = (message: Message) => (
    <div key={message.id} className={`${styles.message} ${styles[message.role]}`}>
      <div className={styles.messageHeader}>
        <span className={styles.roleIcon}>
          {message.role === 'user' ? '👤' : '🤖'}
        </span>
        <span className={styles.timestamp}>
          {message.timestamp.toLocaleTimeString()}
        </span>
      </div>
      
      <div className={styles.messageContent}>
        {message.content}
      </div>

      {message.understanding && (
        <div className={styles.understanding}>
          <strong>Понимание:</strong> {message.understanding}
        </div>
      )}

      {message.clarifyingQuestions && message.clarifyingQuestions.length > 0 && (
        <div className={styles.questions}>
          <strong>Уточняющие вопросы:</strong>
          {message.clarifyingQuestions.map((q, i) => (
            <div key={i} className={styles.questionItem}>
              <div className={styles.questionText}>{q.question}</div>
              {q.type === 'SELECT' && q.options && q.options.length > 0 && (
                <div className={styles.optionsGrid}>
                  {q.options.map((option, j) => (
                    <button
                      key={j}
                      className={styles.optionButton}
                      onClick={() => {
                        setInputValue(option);
                        inputRef.current?.focus();
                      }}
                    >
                      {option}
                    </button>
                  ))}
                </div>
              )}
              {q.type === 'NUMBER' && (
                <input
                  type="number"
                  className={styles.numberInput}
                  placeholder="Введите число..."
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') {
                      setInputValue((e.target as HTMLInputElement).value);
                      handleSendMessage();
                    }
                  }}
                />
              )}
            </div>
          ))}
        </div>
      )}

      {message.dataPreview && message.dataPreview.length > 0 && (
        <div className={styles.preview}>
          <strong>Превью данных:</strong>
          <div className={styles.previewTable}>
            <table>
              <thead>
                <tr>
                  {Object.keys(message.dataPreview[0]).map(key => (
                    <th key={key}>{key}</th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {message.dataPreview.slice(0, 3).map((row, i) => (
                  <tr key={i}>
                    {Object.values(row).map((val, j) => (
                      <td key={j}>{String(val)}</td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <h3>🧪 Генератор тестовых данных</h3>
        {session && (
          <span className={styles.sessionStatus}>
            Статус: {session.status}
            {session.readyForGeneration && ' ✓'}
          </span>
        )}
        {onClose && (
          <button className={styles.closeButton} onClick={onClose}>
            ✕
          </button>
        )}
      </div>

      <div className={styles.messagesContainer}>
        {messages.map(renderMessage)}
        {isLoading && (
          <div className={styles.loading}>
            <span className={styles.spinner}>⏳</span> Обработка...
          </div>
        )}
        <div ref={messagesEndRef} />
      </div>

      {session?.readyForGeneration && !generatedData && (
        <div className={styles.generationPanel}>
          <label>
            Количество записей:
            <input
              type="number"
              value={recordCount}
              onChange={e => setRecordCount(parseInt(e.target.value) || 100)}
              min={1}
              max={10000}
            />
          </label>
          <button
            className={styles.generateButton}
            onClick={handleGenerate}
            disabled={isGenerating}
          >
            {isGenerating ? '⏳ Генерация...' : '🚀 Сгенерировать'}
          </button>
        </div>
      )}

      {generatedData && (
        <div className={styles.actionsPanel}>
          <button onClick={() => setShowPreview(!showPreview)}>
            {showPreview ? '🙈 Скрыть' : '👁️ Показать'} данные
          </button>
          <select 
            value={exportFormat} 
            onChange={e => setExportFormat(e.target.value as ExportFormat)}
          >
            <option value="JSON">JSON</option>
            <option value="CSV">CSV</option>
            <option value="SQL">SQL</option>
          </select>
          <button onClick={() => handleExport(exportFormat)}>
            📥 Экспорт
          </button>
          {testCaseId && (
            <button onClick={handleBindToTestCase}>
              🔗 Привязать к тест-кейсу
            </button>
          )}
        </div>
      )}

      {showPreview && generatedData && (
        <div className={styles.fullPreview}>
          <h4>Сгенерированные данные ({generatedData.length} записей)</h4>
          <div className={styles.previewScroll}>
            <table>
              <thead>
                <tr>
                  {Object.keys(generatedData[0]).map(key => (
                    <th key={key}>{key}</th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {generatedData.slice(0, 50).map((row, i) => (
                  <tr key={i}>
                    {Object.values(row).map((val, j) => (
                      <td key={j}>{String(val)}</td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
            {generatedData.length > 50 && (
              <p className={styles.moreRows}>
                ... и ещё {generatedData.length - 50} записей
              </p>
            )}
          </div>
        </div>
      )}

      <div className={styles.inputContainer}>
        <textarea
          ref={inputRef}
          value={inputValue}
          onChange={e => setInputValue(e.target.value)}
          onKeyDown={handleKeyDown}
          placeholder={initError ? "Сервер недоступен. Введите текст и попробуйте позже..." : "Опишите, какие тестовые данные вам нужны..."}
          disabled={isLoading}
          rows={3}
        />
        <button
          className={styles.sendButton}
          onClick={handleSendMessage}
          disabled={!inputValue.trim() || isLoading || !session}
        >
          Отправить ➤
        </button>
      </div>
    </div>
  );
};

export default ConversationalDataGenerator;