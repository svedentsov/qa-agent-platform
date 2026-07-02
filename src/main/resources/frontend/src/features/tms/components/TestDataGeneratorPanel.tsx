import React, { useState, useRef, useEffect, useCallback } from 'react';
import {
  createSession,
  sendMessage,
  generateDataset,
  getDataPreview,
  bindToTestCase,
  downloadData,
  SessionResponse,
  ChatResponse,
  ClarifyingQuestion,
  ExportFormat,
  GeneratedDataRow
} from '../api/testDataConversationalApi';
import styles from './TestDataGeneratorPanel.module.css';

interface Message {
  id: string;
  role: 'user' | 'assistant';
  content: string;
  timestamp: Date;
  clarifyingQuestions?: ClarifyingQuestion[];
  dataPreview?: GeneratedDataRow[];
  readyForGeneration?: boolean;
}

interface TestDataGeneratorPanelProps {
  projectId?: string;
  testCaseId?: string;
  onDataGenerated?: (data: GeneratedDataRow[]) => void;
  onBindingCreated?: (testCaseId: string) => void;
}

export const TestDataGeneratorPanel: React.FC<TestDataGeneratorPanelProps> = ({
  projectId,
  testCaseId,
  onDataGenerated,
  onBindingCreated
}) => {
  const [session, setSession] = useState<SessionResponse | null>(null);
  const [messages, setMessages] = useState<Message[]>([]);
  const [inputValue, setInputValue] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [isGenerating, setIsGenerating] = useState(false);
  const [generatedData, setGeneratedData] = useState<GeneratedDataRow[] | null>(null);
  const [recordCount, setRecordCount] = useState(100);
  const [showPreview, setShowPreview] = useState(false);
  
  const messagesEndRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLTextAreaElement>(null);

  // Автоскролл к последнему сообщению
  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages]);

  // Инициализация сессии
  const initSession = useCallback(async () => {
    try {
      const newSession = await createSession(projectId);
      setSession(newSession);
      
      // Добавляем приветственное сообщение
      setMessages([{
        id: 'welcome',
        role: 'assistant',
        content: 'Привет! Я помогу вам сгенерировать тестовые данные. Опишите, какие данные вам нужны, например:\n\n• "Данные для формы регистрации: email, пароль, имя"\n• "100 записей клиентов с балансом от 1000 до 10000"\n• "Тестовые заказы с товарами и доставкой"',
        timestamp: new Date()
      }]);
    } catch (error) {
      console.error('Не удалось создать сессию:', error);
    }
  }, [projectId]);

  useEffect(() => {
    initSession();
  }, [initSession]);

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
        timestamp: new Date(),
        clarifyingQuestions: response.clarifyingQuestions,
        dataPreview: response.dataPreview,
        readyForGeneration: response.readyForGeneration
      };

      setMessages(prev => [...prev, assistantMessage]);
      
      // Обновляем статус сессии
      if (response.readyForGeneration) {
        setSession(prev => prev ? { ...prev, readyForGeneration: true } : null);
      }
    } catch (error) {
      console.error('Не удалось отправить сообщение:', error);
      setMessages(prev => [...prev, {
        id: `error-${Date.now()}`,
        role: 'assistant',
        content: 'Произошла ошибка при обработке запроса. Попробуйте ещё раз.',
        timestamp: new Date()
      }]);
    } finally {
      setIsLoading(false);
    }
  };

  // Обработка выбора варианта ответа
  const handleQuestionAnswer = async (questionId: string, answer: string) => {
    setInputValue(prev => prev + (prev ? ' ' : '') + answer);
    inputRef.current?.focus();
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
        
        setMessages(prev => [...prev, {
          id: `generated-${Date.now()}`,
          role: 'assistant',
          content: `✅ Успешно сгенерировано ${response.count} записей! Вы можете просмотреть данные, экспортировать их или привязать к тест-кейсу.`,
          timestamp: new Date(),
          readyForGeneration: false
        }]);

        onDataGenerated?.(response.data);
      } else {
        setMessages(prev => [...prev, {
          id: `error-${Date.now()}`,
          role: 'assistant',
          content: `❌ Ошибка генерации: ${response.error || 'Неизвестная ошибка'}`,
          timestamp: new Date()
        }]);
      }
    } catch (error) {
      console.error('Не удалось сгенерировать:', error);
    } finally {
      setIsGenerating(false);
    }
  };

  // Привязка к тест-кейсу
  const handleBindToTestCase = async () => {
    if (!session || !testCaseId || !generatedData) return;

    try {
      const response = await bindToTestCase(session.sessionId, testCaseId);
      
      if (response.success) {
        setMessages(prev => [...prev, {
          id: `bound-${Date.now()}`,
          role: 'assistant',
          content: `✅ Данные успешно привязаны к тест-кейсу!\n\n${response.binding?.summary || ''}`,
          timestamp: new Date()
        }]);
        
        onBindingCreated?.(testCaseId);
      }
    } catch (error) {
      console.error('Не удалось привязать данные:', error);
    }
  };

  // Экспорт данных
  const handleExport = async (format: ExportFormat) => {
    if (!session || !generatedData) return;
    
    await downloadData(session.sessionId, format, `test-data-${session.sessionId.slice(0, 8)}`);
  };

  // Обработка Enter
  const handleKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSendMessage();
    }
  };

  return (
    <div className={styles.container}>
      {/* Header */}
      <div className={styles.header}>
        <div className={styles.headerTitle}>
          <span className={styles.headerIcon}>🤖</span>
          Генератор тестовых данных
        </div>
        {session && (
          <div className={styles.sessionInfo}>
            <span className={`${styles.status} ${styles[session.status.toLowerCase()]}`}>
              {session.status}
            </span>
          </div>
        )}
      </div>

      {/* Messages */}
      <div className={styles.messagesContainer}>
        {messages.map((message) => (
          <div
            key={message.id}
            className={`${styles.message} ${styles[message.role]}`}
          >
            <div className={styles.messageContent}>
              {message.content.split('\n').map((line, i) => (
                <p key={i}>{line}</p>
              ))}
            </div>

            {/* Clarifying Questions */}
            {message.clarifyingQuestions && message.clarifyingQuestions.length > 0 && (
              <div className={styles.questions}>
                {message.clarifyingQuestions.map((q) => (
                  <div key={q.id} className={styles.question}>
                    <div className={styles.questionText}>{q.question}</div>
                    {q.options && (
                      <div className={styles.questionOptions}>
                        {q.options.map((option, i) => (
                          <button
                            key={i}
                            className={styles.optionButton}
                            onClick={() => handleQuestionAnswer(q.id, option)}
                          >
                            {option}
                          </button>
                        ))}
                      </div>
                    )}
                  </div>
                ))}
              </div>
            )}

            {/* Data Preview */}
            {message.dataPreview && message.dataPreview.length > 0 && (
              <div className={styles.previewSection}>
                <div className={styles.previewHeader}>
                  <span>📊 Превью данных</span>
                  <button
                    className={styles.previewToggle}
                    onClick={() => setShowPreview(!showPreview)}
                  >
                    {showPreview ? 'Скрыть' : 'Показать'}
                  </button>
                </div>
                {showPreview && (
                  <div className={styles.previewTable}>
                    <table>
                      <thead>
                        <tr>
                          {Object.keys(message.dataPreview[0]).map((key) => (
                            <th key={key}>{key}</th>
                          ))}
                        </tr>
                      </thead>
                      <tbody>
                        {message.dataPreview.slice(0, 5).map((row, i) => (
                          <tr key={i}>
                            {Object.values(row).map((value, j) => (
                              <td key={j}>{String(value)}</td>
                            ))}
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            )}
          </div>
        ))}
        
        {isLoading && (
          <div className={`${styles.message} ${styles.assistant}`}>
            <div className={styles.typing}>
              <span></span>
              <span></span>
              <span></span>
            </div>
          </div>
        )}
        
        <div ref={messagesEndRef} />
      </div>

      {/* Generation Panel */}
      {session?.readyForGeneration && !generatedData && (
        <div className={styles.generationPanel}>
          <div className={styles.recordCountInput}>
            <label>Количество записей:</label>
            <input
              type="number"
              value={recordCount}
              onChange={(e) => setRecordCount(Math.max(1, parseInt(e.target.value) || 1))}
              min={1}
              max={10000}
            />
          </div>
          <button
            className={styles.generateButton}
            onClick={handleGenerate}
            disabled={isGenerating}
          >
            {isGenerating ? '⏳ Генерация...' : '🚀 Сгенерировать'}
          </button>
        </div>
      )}

      {/* Actions Panel */}
      {generatedData && (
        <div className={styles.actionsPanel}>
          <button
            className={styles.actionButton}
            onClick={() => setShowPreview(!showPreview)}
          >
            👁️ {showPreview ? 'Скрыть' : 'Показать'} данные
          </button>
          
          <div className={styles.exportButtons}>
            <button
              className={styles.exportButton}
              onClick={() => handleExport('JSON')}
            >
              📄 JSON
            </button>
            <button
              className={styles.exportButton}
              onClick={() => handleExport('CSV')}
            >
              📊 CSV
            </button>
            <button
              className={styles.exportButton}
              onClick={() => handleExport('SQL')}
            >
              🗄️ SQL
            </button>
          </div>

          {testCaseId && (
            <button
              className={styles.bindButton}
              onClick={handleBindToTestCase}
            >
              🔗 Привязать к тест-кейсу
            </button>
          )}

          <button
            className={styles.newSessionButton}
            onClick={() => {
              setGeneratedData(null);
              initSession();
            }}
          >
            🔄 Новая генерация
          </button>
        </div>
      )}

      {/* Input */}
      <div className={styles.inputContainer}>
        <textarea
          ref={inputRef}
          value={inputValue}
          onChange={(e) => setInputValue(e.target.value)}
          onKeyDown={handleKeyDown}
          placeholder="Опишите, какие тестовые данные вам нужны..."
          rows={2}
          disabled={isLoading || isGenerating}
        />
        <button
          className={styles.sendButton}
          onClick={handleSendMessage}
          disabled={!inputValue.trim() || isLoading || isGenerating}
        >
          {isLoading ? '⏳' : '📤'}
        </button>
      </div>
    </div>
  );
};

export default TestDataGeneratorPanel;
