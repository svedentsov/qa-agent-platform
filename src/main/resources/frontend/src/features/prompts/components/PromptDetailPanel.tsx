/**
 * Панель деталей промпта
 */

import React from 'react';
import { MessageSquare } from 'lucide-react';
import { DetailPanel } from '../../../components/containers';
import { Button } from '../../../components/elements';
import { UserPrompt } from '../types';
import { usePromptStore } from '../store/usePromptStore';
import { useRouter } from '../../../hooks/useRouter';
import { useChatSessions } from '../../../hooks/useChatSessions';
import { confirmAction } from '@/components/confirmation/confirmAction';
import styles from './PromptDetailPanel.module.css';

interface PromptDetailPanelProps {
    prompt: UserPrompt;
}

export const PromptDetailPanel: React.FC<PromptDetailPanelProps> = ({ prompt }) => {
    const { navigate } = useRouter();
    const { createChat } = useChatSessions('');
    const isSystemTemplate = Boolean(prompt.isSystemTemplate);
    const { 
        openModal, 
        deletePrompt, 
        setDetailedPrompt,
        detailedPrompt,
        sortedPrompts,
        navigatePrev,
        navigateNext
    } = usePromptStore();
    
    const handleEdit = () => {
        openModal('edit', prompt);
    };
    
    const handleDelete = async () => {
        if (await confirmAction(`Удалить промпт "${prompt.name}"?`)) {
            await deletePrompt(prompt.id);
            setDetailedPrompt(null);
        }
    };
    
    const handleClose = () => {
        setDetailedPrompt(null);
    };

    const handleUseInChat = async () => {
        try {
            const newChat = await createChat();
            navigate(`/chat?sessionId=${newChat.sessionId}&promptId=${prompt.id}`);
        } catch {
            // useChatSessions already reports the create error to the user.
        }
    };
    
    // Навигация
    const currentIndex = sortedPrompts.findIndex(p => p.id === prompt.id);
    const hasPrev = currentIndex > 0;
    const hasNext = currentIndex < sortedPrompts.length - 1;
    
    const navigationActions = (
        <div className={styles.navigation}>
            <button 
                className={styles.navButton}
                onClick={navigatePrev}
                disabled={!hasPrev}
                title="Предыдущий (Shift+Enter)"
            >
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                    <path d="M15 18l-6-6 6-6" />
                </svg>
            </button>
            <span className={styles.navCounter}>
                {currentIndex + 1} / {sortedPrompts.length}
            </span>
            <button 
                className={styles.navButton}
                onClick={navigateNext}
                disabled={!hasNext}
                title="Следующий (Enter)"
            >
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                    <path d="M9 18l6-6-6-6" />
                </svg>
            </button>
        </div>
    );
    
    const headerActions = (
        <div className={styles.headerActions}>
            {navigationActions}
            {!isSystemTemplate && (
                <Button variant="ghost" size="small" onClick={handleEdit}>
                    Редактировать
                </Button>
            )}
        </div>
    );
    
    return (
        <DetailPanel
            title={prompt.name}
            subtitle={prompt.categoryName}
            actions={headerActions}
            onClose={handleClose}
            width="420px"
        >
            <div className={styles.content}>
                {/* Описание */}
                {prompt.description && (
                    <section className={styles.section}>
                        <h4 className={styles.sectionTitle}>Описание</h4>
                        <p className={styles.description}>{prompt.description}</p>
                    </section>
                )}
                
                {/* Переменные */}
                {prompt.variables && prompt.variables.length > 0 && (
                    <section className={styles.section}>
                        <h4 className={styles.sectionTitle}>Переменные</h4>
                        <div className={styles.variables}>
                            {prompt.variables.map((variable, index) => (
                                <span key={index} className={styles.variable}>
                                    {`{{${typeof variable === 'string' ? variable : variable.name}}}`}
                                </span>
                            ))}
                        </div>
                    </section>
                )}
                
                {/* Содержимое */}
                <section className={styles.section}>
                    <h4 className={styles.sectionTitle}>Содержимое</h4>
                    <pre className={styles.contentBody}>{prompt.content}</pre>
                </section>
                
                {/* Мета-информация */}
                <section className={styles.section}>
                    <div className={styles.meta}>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Использований</span>
                            <span className={styles.metaValue}>{prompt.usageCount || 0}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Тип</span>
                            <span className={styles.metaValue}>
                                {isSystemTemplate ? 'Системный шаблон' : 'Пользовательский'}
                            </span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Обновлён</span>
                            <span className={styles.metaValue}>
                                {prompt.updatedAt 
                                    ? new Date(prompt.updatedAt).toLocaleDateString('ru-RU')
                                    : '—'}
                            </span>
                        </div>
                    </div>
                </section>
                
                {/* Действия */}
                <div className={styles.actions}>
                    <Button variant="outline" size="small" onClick={handleUseInChat}>
                        <MessageSquare size={14} />
                        Использовать в чате
                    </Button>
                    {!isSystemTemplate && (
                        <Button variant="danger" size="small" onClick={handleDelete}>
                            Удалить
                        </Button>
                    )}
                </div>
            </div>
        </DetailPanel>
    );
};

export default PromptDetailPanel;
