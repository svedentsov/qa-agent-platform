import React, { FC, useState, useEffect } from 'react';
import {
    Sparkles, Wrench, Book, Zap, User, Tag, Braces,
    ArrowLeft, Bot, Play, Hammer, Search, Database, FileText,
    Send, Terminal, AlertCircle, ShieldCheck
} from 'lucide-react';
import { useMutation } from '@tanstack/react-query';
import { api } from '../../api';
import { AgentDefinition, AgentResult } from '../../types';
import toast from 'react-hot-toast';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { AgentDetailsToolbar } from './components/AgentDetailsToolbar';
import styles from './AgentDetails.module.css';

// 1. Вкладка Промпт (Редактирование)
const PromptView: FC<{ agent: AgentDefinition }> = ({ agent }) => (
    <div className={styles.promptContainer}>
        <div className={styles.section}>
            <h3 className={styles.sectionTitle}>Системные инструкции</h3>
            <p className={styles.descriptionText}>
                Определите поведение агента, его миссию и ограничения.
            </p>
        </div>
        <textarea
            className={`${styles.promptEditor} customScrollbar`}
            defaultValue={`Вы — агент ${agent.name}, уровень доступа ${agent.level}.\n\nМИССИЯ:\n${agent.description}\n\nВыполняйте задачи эффективно и возвращайте результаты в формате JSON.`}
        />
        <div className={styles.savePanel}>
            <button className={styles.primaryButton}>Сохранить изменения</button>
        </div>
    </div>
);

// 2. Вкладка Инструменты
const ToolsView: FC = () => {
    // Моковые инструменты
    const TOOLS = [
        { name: 'Git Инспектор', icon: Search, badge: 'git-inspector', desc: 'Анализ изменений в репозитории.' },
        { name: 'SAST Сканер', icon: ShieldCheck, badge: 'sast', desc: 'Статический анализ безопасности кода.' },
        { name: 'Создание Jira', icon: Tag, badge: 'jira-ticket-creator', desc: 'Создание задач в Jira.' },
        { name: 'Запрос к Графу', icon: Database, badge: 'knowledge-graph', desc: 'Запросы к графу знаний Neo4j.' }
    ];

    return (
        <div className={styles.toolsGrid}>
            {TOOLS.map(tool => (
                <div key={tool.badge} className={styles.toolCard}>
                    <div className={styles.toolIconBox}>
                        <tool.icon size={18} />
                    </div>
                    <div className={styles.toolContent}>
                        <div className={styles.toolHeader}>
                            <span className={styles.toolName}>{tool.name}</span>
                            <span className={styles.toolBadge}>{tool.badge}</span>
                        </div>
                        <p className={styles.toolDesc}>{tool.desc}</p>
                    </div>
                </div>
            ))}
        </div>
    );
};

// 3. Вкладка Знания
const KnowledgeView: FC = () => (
    <div className={styles.emptyState}>
        <Book className={styles.emptyIcon} />
        <h3>Базы знаний не подключены</h3>
        <p className={styles.descriptionText}>Прикрепите документы или подключите векторное хранилище, чтобы дать этому агенту контекст.</p>
        <button className={styles.primaryButton}>Добавить знания</button>
    </div>
);

// 4. Режим ЗАПУСК
const RunView: FC<{ agent: AgentDefinition }> = ({ agent }) => {
    const [input, setInput] = useState('{}');
    const [history, setHistory] = useState<Array<{role: 'user' | 'ai', content: any, isError?: boolean}>>([
        { role: 'ai', content: `Агент ${agent.name} готов к тестированию. Введите аргументы (JSON).` }
    ]);

    const testMutation = useMutation<AgentResult, Error, { agentName: string; args: Record<string, any> }>({
        mutationFn: (variables) => api.testAgent(variables.agentName, variables.args),
        onSuccess: (data) => {
            setHistory(prev => [...prev, { role: 'ai', content: data }]);
        },
        onError: (error) => {
            setHistory(prev => [...prev, { role: 'ai', content: error.message, isError: true }]);
            toast.error(`Ошибка: ${error.message}`);
        },
    });

    const handleRun = () => {
        if (!input.trim()) return;

        let args = {};
        try {
            args = JSON.parse(input);
        } catch (e) {
            toast.error("Невалидный JSON");
            return;
        }

        setHistory(prev => [...prev, { role: 'user', content: input }]);
        testMutation.mutate({ agentName: agent.name, args });
    };

    return (
        <div className={styles.runContainer}>
            <div className={`${styles.chatArea} customScrollbar`}>
                {history.map((msg, idx) => (
                    <div key={idx} className={`${styles.chatMessage} ${styles[msg.role]}`}>
                        {msg.role === 'ai' && (
                            <div className={`${styles.chatAvatar} ${styles.ai}`}>
                                <Bot size={20} />
                            </div>
                        )}
                        <div className={styles.chatBubble}>
                            {typeof msg.content === 'string' ? msg.content : (
                                <>
                                    <div style={{fontWeight: 600, marginBottom: '0.5rem'}}>Результат выполнения:</div>
                                    <pre className={`${styles.jsonResult} customScrollbar`}>
                                        {JSON.stringify(msg.content, null, 2)}
                                    </pre>
                                </>
                            )}
                        </div>
                        {msg.role === 'user' && (
                            <div className={`${styles.chatAvatar} ${styles.user}`}>
                                <User size={20} />
                            </div>
                        )}
                    </div>
                ))}
                {testMutation.isPending && (
                    <div className={`${styles.chatMessage} ${styles.assistant}`}>
                         <div className={`${styles.chatAvatar} ${styles.ai}`}><Bot size={20} /></div>
                         <div className={styles.chatBubble}>
                             <div style={{display:'flex', alignItems:'center', gap:'0.5rem'}}>
                                 <Terminal size={16} className="animate-spin"/> Выполняю...
                             </div>
                         </div>
                    </div>
                )}
            </div>

            <div className={styles.inputArea}>
                <div className={styles.inputWrapper}>
                    <textarea
                        className={styles.runInput}
                        value={input}
                        onChange={(e) => setInput(e.target.value)}
                        placeholder='Введите аргументы в формате JSON, например: { "key": "value" }'
                        onKeyDown={(e) => {
                            if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) {
                                handleRun();
                            }
                        }}
                    />
                    <button
                        className={styles.runButton}
                        onClick={handleRun}
                        disabled={testMutation.isPending}
                        title="Запустить (Ctrl+Enter)"
                    >
                        <Send size={16} />
                    </button>
                </div>
            </div>
        </div>
    );
};


// --- Main Component ---

interface AgentDetailsProps {
    agent: AgentDefinition;
    onBack: () => void;
}

const MENU_ITEMS = [
    { id: 'prompt', label: 'Промпт', icon: Sparkles, desc: 'Настройка инструкций' },
    { id: 'tools', label: 'Инструменты', icon: Wrench, desc: 'Доступные функции' },
    { id: 'knowledge', label: 'Знания', icon: Book, desc: 'Документы и данные' },
    { id: 'triggers', label: 'Триггеры', icon: Zap, desc: 'Авто-запуск задач' },
    { id: 'escalations', label: 'Эскалации', icon: User, desc: 'Участие человека' },
    { id: 'metadata', label: 'Метаданные', icon: Tag, desc: 'Конфигурация' },
];

export const AgentDetails: FC<AgentDetailsProps> = ({ agent, onBack }) => {
    const [activeTab, setActiveTab] = useState('prompt');
    const [viewMode, setViewMode] = useState<'run' | 'build'>('build');
    const setToolbar = usePageTitleStore(state => state.setToolbar);
    const setTitle = usePageTitleStore(state => state.setTitle);

    // Устанавливаем кастомный тулбар в глобальный хедер
    useEffect(() => {
        // Очищаем стандартный заголовок, чтобы не мешал
        setTitle(null);
        setToolbar(
            <AgentDetailsToolbar
                agent={agent}
                onBack={onBack}
                viewMode={viewMode}
                setViewMode={setViewMode}
            />
        );

        // Очистка при размонтировании
        return () => {
            setToolbar(null);
        };
    }, [agent, onBack, viewMode, setToolbar, setTitle]);


    const renderContent = () => {
        if (viewMode === 'run') {
            return <RunView agent={agent} />;
        }

        switch (activeTab) {
            case 'prompt': return <PromptView agent={agent} />;
            case 'tools': return <ToolsView />;
            case 'knowledge': return <KnowledgeView />;
            default: return (
                <div className={styles.emptyState}>
                    <AlertCircle className={styles.emptyIcon} />
                    <h3>Раздел в разработке</h3>
                    <p className={styles.descriptionText}>Конфигурация для раздела "{activeTab}" еще не реализована.</p>
                </div>
            );
        }
    };

    return (
        <div className={styles.container}>
            {/* LEFT SIDEBAR - Only visible in Build mode */}
            {viewMode === 'build' && (
                <div className={styles.sidebar}>
                    <div className={styles.menuList}>
                        {MENU_ITEMS.map(item => (
                            <button
                                key={item.id}
                                className={`${styles.menuItem} ${activeTab === item.id ? styles.active : ''}`}
                                onClick={() => setActiveTab(item.id)}
                            >
                                <item.icon className={styles.menuIcon} />
                                <div style={{display:'flex', flexDirection:'column'}}>
                                    <span>{item.label}</span>
                                    {/* Subtitle */}
                                    <span style={{fontSize:'0.7rem', opacity:0.7, fontWeight:'normal'}}>{item.desc}</span>
                                </div>
                            </button>
                        ))}
                    </div>
                </div>
            )}

            {/* MAIN CONTENT */}
            <div className={styles.content}>
                {/* DYNAMIC BODY */}
                <div className={`${styles.scrollArea} customScrollbar`} style={{padding: viewMode === 'run' ? 0 : '2rem'}}>
                    {renderContent()}
                </div>
            </div>
        </div>
    );
};
