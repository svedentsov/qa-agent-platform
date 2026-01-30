import React, { FC, useState, useEffect, useRef, useCallback } from 'react';
import { Sparkles, Wrench, Book, Loader2, AlertCircle, Send, Bot } from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../../api';
import { AgentDefinition, AgentResult } from '../../types';
import toast from 'react-hot-toast';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { AgentDetailsToolbar } from './components/AgentDetailsToolbar';
import { CodeEditor } from '../prompts/components/CodeEditor';
import styles from './AgentDetails.module.css';

const PromptView: FC<{
    agent: AgentDefinition;
    onStateChange: (state: { isDirty: boolean; isSaving: boolean; onSave: () => void; onReset: () => void }) => void
}> = ({ agent, onStateChange }) => {
    const queryClient = useQueryClient();
    const [content, setContent] = useState('');
    const [isDirty, setIsDirty] = useState(false);
    const initialContentRef = useRef('');

    const { data: serverContent, isLoading, isError, refetch } = useQuery({
        queryKey: ['prompt', agent.name],
        queryFn: () => api.getPromptContent(agent.name),
        retry: false
    });

    useEffect(() => {
        if (serverContent !== undefined) {
            setContent(serverContent);
            initialContentRef.current = serverContent;
            setIsDirty(false);
        }
    }, [serverContent]);

    const saveMutation = useMutation({
        mutationFn: () => api.savePrompt(agent.name, content),
        onSuccess: () => {
            toast.success('Сохранено');
            initialContentRef.current = content;
            setIsDirty(false);
            queryClient.invalidateQueries({ queryKey: ['prompt', agent.name] });
        },
        onError: (e: Error) => toast.error(e.message)
    });

    const resetMutation = useMutation({
        mutationFn: () => api.resetPrompt(agent.name),
        onSuccess: () => {
            toast.success('Сброшено');
            refetch();
        }
    });

    const handleSave = useCallback(() => saveMutation.mutate(), [saveMutation]);
    const handleReset = useCallback(() => confirm('Сбросить промпт?') && resetMutation.mutate(), [resetMutation]);

    useEffect(() => {
        onStateChange({
            isDirty,
            isSaving: saveMutation.isPending,
            onSave: handleSave,
            onReset: handleReset
        });
    }, [isDirty, saveMutation.isPending, handleSave, handleReset, onStateChange]);

    if (isLoading) return <div className={styles.loadingCenter}><Loader2 className="animate-spin" /></div>;
    if (isError) return (
        <div className={styles.emptyState}>
            <AlertCircle className={styles.emptyIcon} />
            <h3>Конфигурация не найдена</h3>
            <p>Промпт для <code>{agent.name}</code> не настроен.</p>
        </div>
    );

    return (
        <div className={styles.promptContainer}>
            <div className={styles.editorBox}>
                <CodeEditor
                    content={content}
                    onChange={(val) => { setContent(val); setIsDirty(val !== initialContentRef.current); }}
                    hideLineNumbers
                />
            </div>
        </div>
    );
};

const RunView: FC<{ agent: AgentDefinition }> = ({ agent }) => {
    const [input, setInput] = useState('{}');
    const [history, setHistory] = useState<Array<{role: 'user' | 'ai', content: any}>>([]);

    const testMutation = useMutation({
        mutationFn: (args: any) => api.testAgent(agent.name, args),
        onSuccess: (data) => setHistory(prev => [...prev, { role: 'ai', content: data }]),
        onError: (e: Error) => toast.error(e.message)
    });

    const handleRun = () => {
        try {
            const args = JSON.parse(input);
            setHistory(prev => [...prev, { role: 'user', content: input }]);
            testMutation.mutate(args);
        } catch (e) { toast.error("Ошибка JSON"); }
    };

    return (
        <div className={styles.runContainer}>
            <div className={`${styles.chatArea} customScrollbar`}>
                {history.map((msg, i) => (
                    <div key={i} className={`${styles.chatMessage} ${msg.role === 'user' ? styles.user : styles.assistant}`}>
                        <div className={styles.chatBubble}>
                            {typeof msg.content === 'string' ? msg.content : <pre className={styles.jsonResult}>{JSON.stringify(msg.content, null, 2)}</pre>}
                        </div>
                    </div>
                ))}
            </div>
            <div className={styles.inputArea}>
                <div className={styles.inputWrapper}>
                    <textarea className={styles.runInput} value={input} onChange={e => setInput(e.target.value)} placeholder='Аргументы...' />
                    <button className={styles.runButton} onClick={handleRun} disabled={testMutation.isPending}><Send size={16} /></button>
                </div>
            </div>
        </div>
    );
};

export const AgentDetails: FC<{ agent: AgentDefinition; onBack: () => void }> = ({ agent, onBack }) => {
    const [activeTab, setActiveTab] = useState('prompt');
    const [viewMode, setViewMode] = useState<'run' | 'build'>('build');
    const [promptState, setPromptState] = useState({ isDirty: false, isSaving: false, onSave: () => {}, onReset: () => {} });
    const { setToolbar, setTitle } = usePageTitleStore();

    useEffect(() => {
        setTitle(null);
        setToolbar(
            <AgentDetailsToolbar
                agent={agent}
                onBack={onBack}
                viewMode={viewMode}
                setViewMode={setViewMode}
                activeTab={activeTab}
                {...promptState}
            />
        );
        return () => setToolbar(null);
    }, [agent, onBack, viewMode, activeTab, promptState, setToolbar, setTitle]);

    return (
        <div className={styles.container}>
            {viewMode === 'build' && (
                <div className={styles.sidebar}>
                    <div className={styles.menuList}>
                        {[
                            { id: 'prompt', label: 'Промпт', icon: Sparkles, desc: 'Логика' },
                            { id: 'tools', label: 'Инструменты', icon: Wrench, desc: 'Функции' },
                            { id: 'knowledge', label: 'Знания', icon: Book, desc: 'Контекст' }
                        ].map(item => (
                            <button key={item.id} className={`${styles.menuItem} ${activeTab === item.id ? styles.active : ''}`} onClick={() => setActiveTab(item.id)}>
                                <item.icon className={styles.menuIcon} />
                                <div style={{display:'flex', flexDirection:'column'}}>
                                    <span>{item.label}</span>
                                    <span style={{fontSize:'0.7rem', opacity:0.7}}>{item.desc}</span>
                                </div>
                            </button>
                        ))}
                    </div>
                </div>
            )}
            <div className={styles.content}>
                <div className={`${styles.scrollArea} customScrollbar`} style={{padding: viewMode === 'run' ? 0 : '1.5rem'}}>
                    {viewMode === 'run' ? (
                        <RunView agent={agent} />
                    ) : (
                        activeTab === 'prompt' ? (
                            <PromptView agent={agent} onStateChange={setPromptState} />
                        ) : (
                            <div className={styles.emptyState}>Раздел в разработке</div>
                        )
                    )}
                </div>
            </div>
        </div>
    );
};
