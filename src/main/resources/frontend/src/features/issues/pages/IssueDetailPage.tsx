import React, { useEffect } from 'react';
import { ArrowLeft, Edit2, Trash2, MessageSquare, Link2, BarChart3 } from 'lucide-react';
import { useIssuesStore } from '../store/useIssuesStore';
import { useIssueParams } from '../hooks/useIssueParams';
import { StatusBadge } from '../components/StatusBadge';
import { CommentsList } from '../components/CommentsList';
import { IssueRelationsList } from '../components/IssueRelationsList';
import { IssueActivityLog } from '../components/IssueActivityLog';
import { formatDate, formatDateTime, formatRelativeTime } from '../utils/formatters';
import { useRouter } from '../../../hooks/useRouter';
import styles from './IssueDetailPage.module.css';

/**
 * Р”РµС‚Р°Р»СЊРЅР°СЏ СЃС‚СЂР°РЅРёС†Р° Р·Р°РґР°С‡Рё
 */
export const IssueDetailPage: React.FC = () => {
    const { issueId } = useIssueParams();
    const { navigate } = useRouter();

    const currentIssue = useIssuesStore(state => state.currentIssue);
    const loading = useIssuesStore(state => state.loading);
    const fetchIssueById = useIssuesStore(state => state.fetchIssueById);
    const setCurrentIssue = useIssuesStore(state => state.setCurrentIssue);

    useEffect(() => {
        if (issueId) {
            fetchIssueById(issueId);
        }

        return () => {
            setCurrentIssue(null);
        };
    }, [issueId, fetchIssueById, setCurrentIssue]);

    const handleBack = () => {
        navigate('/issues');
    };

    const handleEdit = () => {
        console.log('Edit issue', issueId);
    };

    const handleDelete = () => {
        console.log('Delete issue', issueId);
    };

    if (loading) {
        return (
            <div className={styles.loadingContainer}>
                <div className={styles.spinner} />
                <span>Р—Р°РіСЂСѓР·РєР° Р·Р°РґР°С‡Рё...</span>
            </div>
        );
    }

    if (!issueId) {
        return (
            <div className={styles.errorContainer}>
                <h3>РќРµРєРѕСЂСЂРµРєС‚РЅС‹Р№ URL Р·Р°РґР°С‡Рё</h3>
                <button onClick={handleBack}>Р’РµСЂРЅСѓС‚СЊСЃСЏ Рє СЃРїРёСЃРєСѓ</button>
            </div>
        );
    }

    if (!currentIssue) {
        return (
            <div className={styles.errorContainer}>
                <h3>Р—Р°РґР°С‡Р° РЅРµ РЅР°Р№РґРµРЅР°</h3>
                <button onClick={handleBack}>Р’РµСЂРЅСѓС‚СЊСЃСЏ Рє СЃРїРёСЃРєСѓ</button>
            </div>
        );
    }

    return (
        <div className={styles.container}>
            <div className={styles.header}>
                <button className={styles.backButton} onClick={handleBack}>
                    <ArrowLeft size={16} />
                    <span>Рљ СЃРїРёСЃРєСѓ Р·Р°РґР°С‡</span>
                </button>

                <div className={styles.actions}>
                    <button className={styles.actionButton} onClick={handleEdit}>
                        <Edit2 size={16} />
                        <span>Р РµРґР°РєС‚РёСЂРѕРІР°С‚СЊ</span>
                    </button>
                    <button
                        className={`${styles.actionButton} ${styles.danger}`}
                        onClick={handleDelete}
                    >
                        <Trash2 size={16} />
                        <span>РЈРґР°Р»РёС‚СЊ</span>
                    </button>
                </div>
            </div>

            <div className={styles.content}>
                <div className={styles.mainInfo}>
                    <section>
                        <div className={styles.titleRow}>
                            <span className={styles.issueKey}>{currentIssue.key}</span>
                            <StatusBadge status={currentIssue.status} />
                        </div>
                        <h1 className={styles.title}>{currentIssue.summary}</h1>
                        <p className={styles.description}>
                            {currentIssue.description || 'РћРїРёСЃР°РЅРёРµ РѕС‚СЃСѓС‚СЃС‚РІСѓРµС‚'}
                        </p>
                    </section>

                    <section className={styles.metaGrid}>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>РўРёРї</span>
                            <span className={styles.metaValue}>{currentIssue.type}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>РџСЂРёРѕСЂРёС‚РµС‚</span>
                            <span className={styles.metaValue}>{currentIssue.priority}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Severity</span>
                            <span className={styles.metaValue}>{currentIssue.severity}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>РСЃРїРѕР»РЅРёС‚РµР»СЊ</span>
                            <span className={styles.metaValue}>
                                {currentIssue.assignee?.displayName || 'РќРµ РЅР°Р·РЅР°С‡РµРЅ'}
                            </span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>РЎРѕР·РґР°РЅР°</span>
                            <span className={styles.metaValue}>{formatDateTime(currentIssue.createdAt)}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>РћР±РЅРѕРІР»РµРЅР°</span>
                            <span className={styles.metaValue}>{formatRelativeTime(currentIssue.updatedAt)}</span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>Due date</span>
                            <span className={styles.metaValue}>
                                {currentIssue.dueDate ? formatDate(currentIssue.dueDate) : 'РќРµ СѓРєР°Р·Р°РЅ'}
                            </span>
                        </div>
                        <div className={styles.metaItem}>
                            <span className={styles.metaLabel}>РћС†РµРЅРєР°</span>
                            <span className={styles.metaValue}>
                                {currentIssue.estimatedHours != null ? `${currentIssue.estimatedHours}h` : 'РќРµС‚'}
                            </span>
                        </div>
                    </section>

                    <section className={styles.commentsSection}>
                        <CommentsList issueId={currentIssue.id} />
                    </section>
                </div>

                <aside className={styles.sidebar}>
                    <div className={styles.tabs}>
                        <div className={`${styles.tab} ${styles.active}`}>
                            <MessageSquare size={16} />
                            <span>РљРѕРјРјРµРЅС‚Р°СЂРёРё</span>
                        </div>
                        <div className={styles.tab}>
                            <Link2 size={16} />
                            <span>РЎРІСЏР·Рё</span>
                        </div>
                        <div className={styles.tab}>
                            <BarChart3 size={16} />
                            <span>РСЃС‚РѕСЂРёСЏ</span>
                        </div>
                    </div>

                    <IssueRelationsList issueId={currentIssue.id} />
                    <IssueActivityLog issueId={currentIssue.id} />
                </aside>
            </div>
        </div>
    );
};
