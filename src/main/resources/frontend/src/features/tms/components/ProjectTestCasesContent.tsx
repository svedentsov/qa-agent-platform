import React, { useState, useEffect, useMemo, useRef } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import * as api from '../api/testCaseApi';
import * as testRunApi from '../api/testRunApi';
import * as testPlanApi from '../api/testPlanApi';
import { ProjectDashboard } from './ProjectDashboard';
import { TestCasesList } from './TestCasesList';
import { SourcesTab } from './SourcesTab';
import { TestRunsTab } from './TestRunsTab';
import { TestPlansTab } from './TestPlansTab';
import { SourceAttachModal } from './SourceAttachModal';
import { TraceabilityPage, RequirementEditor, RequirementImportModal, TraceabilityGraph } from './traceability';
import { getProjectRequirements, getRequirementLinks, RequirementDto, RequirementLinkDto } from '../api/requirementsApi';
import { GitBranch, Plus, Loader2 } from 'lucide-react';
import { useRouter } from '../../../hooks/useRouter';
import {
    Heading,
    SectionHeader,
    Button,
    ToggleGroup,
    SidebarLayoutShell,
    SidebarToggleButton,
} from '../../../components';
import { TestingPageSkeleton } from './shared';
import { useTestCasesStore } from '../useTestCasesStore';
import styles from './ProjectTestCasesContent.module.css';

interface ProjectTestCasesContentProps {
    projectId: string;
    sidebar: React.ReactNode;
    onEditTestCase?: (testCaseId: string) => void;
    onCreateTestCase?: () => void;
}

type TabType = 'list' | 'runs' | 'plans' | 'reports' | 'traceability' | 'sources';

const TEST_TABS = [
    { id: 'list', label: 'Тест-кейсы' },
    { id: 'runs', label: 'Тестовые прогоны' },
    { id: 'plans', label: 'Планы тестирования' },
    { id: 'sources', label: 'Отслеживание' },
    { id: 'traceability', label: 'Трассировка' },
    { id: 'reports', label: 'Отчёты' },
];

const PROJECT_TAB_IDS = new Set(TEST_TABS.map((tab) => tab.id));

const tabFromSearch = (search: string): TabType => {
    const tab = new URLSearchParams(search).get('tab');
    return tab && PROJECT_TAB_IDS.has(tab) ? tab as TabType : 'list';
};

export const ProjectTestCasesContent: React.FC<ProjectTestCasesContentProps> = ({
    projectId,
    sidebar,
    onCreateTestCase
}) => {
    const { pathname, search, navigate } = useRouter();
    
    // Get project select timestamp to detect when same project is re-selected
    const projectSelectTimestamp = useTestCasesStore((state) => state.projectSelectTimestamp);
    
    // Refs for loading state tracking
    const hasLoadedOnceRef = useRef(false);
    const prevProjectIdRef = useRef<string | null>(null);
    
    // State for modals - управляем локально, без колбэков от дочерних компонентов
    const [isCreatePlanModalOpen, setIsCreatePlanModalOpen] = useState(false);
    const [isCreateRunModalOpen, setIsCreateRunModalOpen] = useState(false);
    const [isImportModalOpen, setIsImportModalOpen] = useState(false);
    const [isRequirementEditorOpen, setIsRequirementEditorOpen] = useState(false);
    const [isRequirementImportModalOpen, setIsRequirementImportModalOpen] = useState(false);
    const [isTraceabilityGraphOpen, setIsTraceabilityGraphOpen] = useState(false);
    const [isExtractingRequirements, setIsExtractingRequirements] = useState(false);
    
    const [activeTab, setActiveTab] = useState<TabType>(() => tabFromSearch(window.location.search));
    
    // Update URL when tab changes
    const handleTabChange = (tab: string) => {
        const nextTab = tabFromSearch(`?tab=${tab}`);
        setActiveTab(nextTab);
        const browserUrl = new URL(window.location.href);
        browserUrl.searchParams.set('tab', nextTab);
        window.history.replaceState({ pathname, tab: nextTab }, '', `${browserUrl.pathname}${browserUrl.search}${browserUrl.hash}`);
    };
    
    // Ensure URL has tab parameter on first load (defaults to list)
    useEffect(() => {
        const params = new URLSearchParams(window.location.search);
        const tab = params.get('tab');
        if (!tab || !PROJECT_TAB_IDS.has(tab)) {
            const browserUrl = new URL(window.location.href);
            browserUrl.searchParams.set('tab', 'list');
            window.history.replaceState({ pathname, tab: 'list' }, '', `${browserUrl.pathname}${browserUrl.search}${browserUrl.hash}`);
            setActiveTab('list');
        }
    }, [pathname, search]);
    
    // Sync tab with URL when projectId, search, or projectSelectTimestamp changes
    useEffect(() => {
        // Read tab directly from window.location.search for accurate value
        // (search from router may be stale after replaceState calls)
        setActiveTab(tabFromSearch(window.location.search));
    }, [projectId, search, projectSelectTimestamp]); // Trigger on projectId, search or timestamp change
    
    // Also listen for navigation events (when same project is selected)
    useEffect(() => {
        const handlePopState = () => {
            setActiveTab(tabFromSearch(window.location.search));
        };
        
        window.addEventListener('popstate', handlePopState);
        return () => window.removeEventListener('popstate', handlePopState);
    }, []);

    // Fetch project data
    const { data: project, isLoading: isProjectLoading } = useQuery({
        queryKey: ['testCaseProject', projectId],
        queryFn: () => api.getProject(projectId),
        enabled: !!projectId,
    });

    // Fetch test cases (needed for dashboard)
    const { data: testCases = [], isLoading: isTestCasesLoading } = useQuery({
        queryKey: ['testCases', projectId],
        queryFn: () => api.getTestCasesByProject(projectId),
        enabled: !!projectId,
    });

    const isLoading = isProjectLoading || isTestCasesLoading;
    const hasData = testCases.length > 0 || project;

    // Track loading state and project changes
    useEffect(() => {
        if (!projectId) return;
        
        const isProjectChange = prevProjectIdRef.current !== projectId;
        prevProjectIdRef.current = projectId;
        
        if (isProjectChange) {
            hasLoadedOnceRef.current = false;
        }
    }, [projectId]);

    // Fetch requirements for traceability graph
    const { data: requirements = [] } = useQuery<RequirementDto[]>({
        queryKey: ['requirements', projectId],
        queryFn: () => getProjectRequirements(projectId),
        enabled: !!projectId,
    });

    // Fetch links for traceability graph
    const { data: linksData } = useQuery<Record<string, RequirementLinkDto[]>>({
        queryKey: ['requirementLinks', projectId],
        queryFn: async () => {
            if (!requirements || requirements.length === 0) return {};
            const linksPromises = requirements.map(req =>
                getRequirementLinks(req.id).then(links => ({ id: req.id, links: links || [] }))
            );
            const linksResults = await Promise.all(linksPromises);
            const map: Record<string, RequirementLinkDto[]> = {};
            linksResults.forEach(({ id, links }) => {
                map[id] = links;
            });
            return map;
        },
        enabled: !!projectId && requirements.length > 0,
    });

    const linksMap = linksData || {};

    // QueryClient для предзагрузки данных
    const queryClient = useQueryClient();
    
    // Фоновая предзагрузка данных для всех вкладок
    useEffect(() => {
        if (!projectId) return;
        
        // Предзагружаем данные для всех вкладок параллельно
        const prefetchData = async () => {
            // Тестовые прогоны
            queryClient.prefetchQuery({
                queryKey: ['testRuns', projectId],
                queryFn: () => testRunApi.getRunsByProject(projectId),
            });
            
            // Активные прогоны
            queryClient.prefetchQuery({
                queryKey: ['activeTestRuns', projectId],
                queryFn: () => testRunApi.getActiveRuns(projectId),
            });
            
            // Планы тестирования
            queryClient.prefetchQuery({
                queryKey: ['testPlans', projectId],
                queryFn: () => testPlanApi.getPlansByProject(projectId),
            });
            
            // Источники
            queryClient.prefetchQuery({
                queryKey: ['sources', projectId],
                queryFn: () => api.getSourcesByProject(projectId),
            });

        };
        
        prefetchData();
    }, [projectId, queryClient]);

    // Показываем скелетон только при первой загрузке (когда нет данных)
    const showSkeleton = isLoading && !hasLoadedOnceRef.current && !hasData;

    // Функция для получения actions в зависимости от таба
    const getActionsForTab = () => {
        if (activeTab === 'list') {
            return (
                <Button
                    variant="primary"
                    icon={<Plus size={16} />}
                    onClick={() => onCreateTestCase ? onCreateTestCase() : navigate(`/tms/new?projectId=${projectId}`)}
                >
                    Создать тест-кейс
                </Button>
            );
        }
        if (activeTab === 'plans') {
            return (
                <Button
                    variant="primary"
                    icon={<Plus size={16} />}
                    onClick={() => setIsCreatePlanModalOpen(true)}
                >
                    Создать план
                </Button>
            );
        }
        if (activeTab === 'runs') {
            return (
                <Button
                    variant="primary"
                    icon={<Plus size={16} />}
                    onClick={() => setIsCreateRunModalOpen(true)}
                >
                    Создать прогон
                </Button>
            );
        }
        if (activeTab === 'sources') {
            return (
                <Button
                    variant="primary"
                    icon={<Plus size={16} />}
                    onClick={() => setIsImportModalOpen(true)}
                >
                    Добавить источник
                </Button>
            );
        }
        if (activeTab === 'traceability') {
            return (
                <div style={{ display: 'flex', gap: '8px' }}>
                    <Button
                        variant="secondary"
                        onClick={() => setIsTraceabilityGraphOpen(true)}
                    >
                        Граф
                    </Button>
                    <Button
                        variant="secondary"
                        onClick={() => setIsRequirementImportModalOpen(true)}
                        disabled={isExtractingRequirements}
                        icon={isExtractingRequirements ? <Loader2 size={16} className="spin" /> : undefined}
                    >
                        Импорт
                    </Button>
                    <Button
                        variant="primary"
                        icon={<Plus size={16} />}
                        onClick={() => setIsRequirementEditorOpen(true)}
                    >
                        Добавить требование
                    </Button>
                </div>
            );
        }
        return null;
    };

    const tabActions = project ? getActionsForTab() : null;

    return (
        <div className={styles.container}>
            <SidebarLayoutShell
                header={showSkeleton ? (
                    <TestingPageSkeleton part="header" />
                ) : (
                    <SectionHeader
                        isPageHeader
                        className={project ? styles.projectPageHeader : undefined}
                        icon={<SidebarToggleButton sidebarLabel="список проектов" />}
                        title={<><Heading level={2} className={styles.pageTitle}>Тестирование</Heading></>}
                    />
                )}
                sidebar={sidebar}
                persistenceKey="tms-project-list"
                workspaceClassName={styles.workspace}
                contentClassName={styles.content}
            >
                {showSkeleton ? (
                    <>
                        <TestingPageSkeleton part="navigation" />
                        <TestingPageSkeleton />
                    </>
                ) : !project ? (
                    <div className={styles.emptyState}>
                        <p>Проект не найден</p>
                    </div>
                ) : (
                    <>
                        <div
                            className={styles.sectionNavigationRow}
                            data-tms-section-navigation-row="true"
                        >
                            <ToggleGroup
                                options={TEST_TABS}
                                activeOption={activeTab}
                                onChange={handleTabChange}
                                persistState={false}
                                className={styles.pageTabs}
                            />
                            {tabActions && (
                                <div className={styles.sectionNavigationActions}>
                                    {tabActions}
                                </div>
                            )}
                        </div>
                        {/* Content based on active tab - без key чтобы не ре-маунтить при переключении */}
                        {activeTab === 'list' && <TestCasesList projectId={projectId} onCreateTestCase={onCreateTestCase} />}
                        {activeTab === 'runs' && <TestRunsTab projectId={projectId} isCreateModalOpen={isCreateRunModalOpen} onCloseCreateModal={() => setIsCreateRunModalOpen(false)} />}
                        {activeTab === 'plans' && <TestPlansTab projectId={projectId} isCreateModalOpen={isCreatePlanModalOpen} onCloseCreateModal={() => setIsCreatePlanModalOpen(false)} />}
                        {activeTab === 'reports' && <ProjectDashboard testCases={testCases} />}
                        {activeTab === 'traceability' && (
                            <TraceabilityPage
                                projectId={projectId}
                            />
                        )}
                        {activeTab === 'sources' && (
                            <SourcesTab
                                key={`sources-${projectId}`}
                                projectId={projectId}
                                onAttachSource={() => setIsImportModalOpen(true)}
                            />
                        )}
                    </>
                )}
            </SidebarLayoutShell>

            {!showSkeleton && project && (
                <>
                    {/* Import Source Modal */}
                    <SourceAttachModal
                        isOpen={isImportModalOpen}
                        onClose={() => setIsImportModalOpen(false)}
                        title="Добавить источники"
                        projectId={projectId}
                        allowConfluence
                        allowKnowledge
                        allowFiles
                        fileScope="unlinked"
                    />

                    {/* Requirement Editor Modal */}
                    <RequirementEditor
                        isOpen={isRequirementEditorOpen}
                        onClose={() => setIsRequirementEditorOpen(false)}
                        projectId={projectId}
                        onRequirementCreated={() => setIsRequirementEditorOpen(false)}
                    />

                    {/* Requirement Import Modal */}
                    <RequirementImportModal
                        isOpen={isRequirementImportModalOpen}
                        onClose={() => setIsRequirementImportModalOpen(false)}
                        projectId={projectId}
                        onExtractStart={() => setIsExtractingRequirements(true)}
                        onImportComplete={() => {
                            setIsExtractingRequirements(false);
                            setIsRequirementImportModalOpen(false);
                        }}
                    />

                    {/* Traceability Graph Modal */}
                    {isTraceabilityGraphOpen && (
                        <div style={{
                            position: 'fixed',
                            top: 0,
                            left: 0,
                            right: 0,
                            bottom: 0,
                            background: 'rgba(0, 0, 0, 0.8)',
                            display: 'flex',
                            alignItems: 'center',
                            justifyContent: 'center',
                            zIndex: 1000,
                        }}>
                            <div style={{
                                width: '95%',
                                height: '90vh',
                                background: 'var(--color-gray-900, #111827)',
                                borderRadius: '12px',
                                overflow: 'hidden',
                                display: 'flex',
                                flexDirection: 'column',
                            }}>
                                <div style={{
                                    display: 'flex',
                                    justifyContent: 'space-between',
                                    alignItems: 'center',
                                    padding: '12px 16px',
                                    background: 'var(--color-gray-800, #1f2937)',
                                    borderBottom: '1px solid var(--color-gray-700, #374151)',
                                }}>
                                    <h3 style={{ margin: 0, fontSize: '16px', fontWeight: 600, color: 'white', display: 'flex', alignItems: 'center', gap: '8px' }}>
                                        <GitBranch size={18} />
                                        Граф трассировки
                                    </h3>
                                    <button
                                        onClick={() => setIsTraceabilityGraphOpen(false)}
                                        style={{
                                            background: 'none',
                                            border: 'none',
                                            color: 'var(--color-gray-400, #9ca3af)',
                                            cursor: 'pointer',
                                            fontSize: '24px',
                                            padding: '4px 8px',
                                        }}
                                    >
                                        ×
                                    </button>
                                </div>
                                <div style={{ flex: 1 }}>
                                    <TraceabilityGraph
                                        requirements={requirements}
                                        linksMap={linksMap}
                                        onNodeClick={() => {
                                            // Можно добавить переход к требованию
                                        }}
                                    />
                                </div>
                            </div>
                        </div>
                    )}
                </>
            )}
        </div>
    );
};
