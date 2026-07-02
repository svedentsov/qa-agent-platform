import React, { useState, useMemo, useCallback } from 'react';
import { ZoomIn, ZoomOut, Maximize2, Filter, RefreshCw, Loader2, Sparkles } from 'lucide-react';
import styles from './styles/Traceability.module.css';

interface Requirement {
    id: string;
    title: string;
    type: string;
    priority: string;
    status: string;
}

interface Link {
    id: string;
    requirementId: string;
    testCaseId: string;
    testCase?: { id: string; title: string };
    linkType: string;
    confidence: number;
    linkedBy?: string;
}

interface TraceabilityGraphProps {
    requirements: Requirement[];
    testCases?: Requirement[];
    links?: Link[];
    linksMap?: Record<string, Link[]>;
    loading?: boolean;
    onNodeClick?: (node: { id: string; type: 'requirement' | 'testCase' }) => void;
    onBuildConnections?: () => void;
}

interface GraphNode {
    id: string;
    type: 'requirement' | 'testCase';
    title: string;
    x: number;
    y: number;
    status?: string;
    hasLinks: boolean;
}

interface GraphEdge {
    id: string;
    source: string;
    target: string;
    linkType: string;
    confidence: number;
}

const LINK_COLORS: Record<string, string> = {
    VALIDATES: '#10b981',
    COVERS: '#3b82f6',
    TESTS: '#8b5cf6',
    VERIFIES: '#f59e0b',
    REFERENCES: '#6b7280',
    IMPLEMENTS: '#ec4899',
    RELATED_TO: '#14b8a6',
};

const STATUS_COLORS: Record<string, string> = {
    DRAFT: '#6b7280',
    DETAILING: '#3b82f6',
    EDITING: '#f97316',
    PENDING_APPROVAL: '#f59e0b',
    APPROVED: '#10b981',
    ACTIVE: '#10b981',
    ARCHIVED: '#6b7280',
    NEW: '#6b7280',
    REJECTED: '#6b7280',
};

export const TraceabilityGraph: React.FC<TraceabilityGraphProps> = ({
    requirements = [],
    testCases = [],
    links: externalLinks,
    linksMap = {},
    loading = false,
    onNodeClick,
    onBuildConnections,
}) => {
    const [zoom, setZoom] = useState(1);
    const [pan, setPan] = useState({ x: 0, y: 0 });
    const [isDragging, setIsDragging] = useState(false);
    const [dragStart, setDragStart] = useState({ x: 0, y: 0 });
    const [filter, setFilter] = useState<'all' | 'uncovered' | 'covered'>('all');
    const [hoveredNode, setHoveredNode] = useState<string | null>(null);

    // Flatten links from linksMap if provided, otherwise use external links
    const allLinks = useMemo(() => {
        if (externalLinks) return externalLinks;
        const flatLinks: Link[] = [];
        Object.entries(linksMap).forEach(([reqId, reqLinks]) => {
            if (Array.isArray(reqLinks)) {
                reqLinks.forEach(link => {
                    flatLinks.push({
                        ...link,
                        requirementId: reqId,
                    });
                });
            }
        });
        return flatLinks;
    }, [externalLinks, linksMap]);

    // Build graph nodes and edges
    const { nodes, edges } = useMemo(() => {
        const nodes: GraphNode[] = [];
        const edges: GraphEdge[] = [];

        if (!Array.isArray(requirements) || requirements.length === 0) {
            return { nodes, edges };
        }

        // Filter requirements
        const filteredRequirements = requirements.filter(req => {
            const reqLinks = allLinks.filter(l => l.requirementId === req.id);
            if (filter === 'uncovered') return reqLinks.length === 0;
            if (filter === 'covered') return reqLinks.length > 0;
            return true;
        });

        // Calculate positions - requirements on left, test cases on right
        const nodeHeight = 80;
        const requirementWidth = 250;
        const gap = 200;

        // Position requirements
        filteredRequirements.forEach((req, index) => {
            const reqLinks = allLinks.filter(l => l.requirementId === req.id);
            nodes.push({
                id: req.id,
                type: 'requirement',
                title: req.title || 'Untitled',
                x: 50,
                y: 50 + index * nodeHeight,
                status: req.status,
                hasLinks: reqLinks.length > 0,
            });
        });

        // Get unique test cases that have links
        const linkedTestCaseIds = new Set(allLinks.map(l => l.testCaseId));
        const testCaseMap = new Map<string, { title: string; status?: string }>();
        
        // Build test case info from links
        allLinks.forEach(link => {
            if (link.testCase && !testCaseMap.has(link.testCaseId)) {
                testCaseMap.set(link.testCaseId, {
                    title: link.testCase.title,
                    status: 'ACTIVE',
                });
            }
        });

        // Position test cases
        let tcIndex = 0;
        linkedTestCaseIds.forEach(tcId => {
            const tcInfo = testCaseMap.get(tcId) || { title: `TC-${tcId.slice(0, 8)}` };
            nodes.push({
                id: tcId,
                type: 'testCase',
                title: tcInfo.title,
                x: 50 + requirementWidth + gap,
                y: 50 + tcIndex * nodeHeight,
                status: tcInfo.status,
                hasLinks: true,
            });
            tcIndex++;
        });

        // Build edges
        allLinks.forEach(link => {
            if (filteredRequirements.some(r => r.id === link.requirementId)) {
                edges.push({
                    id: link.id,
                    source: link.requirementId,
                    target: link.testCaseId,
                    linkType: link.linkType || 'COVERS',
                    confidence: link.confidence || 100,
                });
            }
        });

        return { nodes, edges };
    }, [requirements, allLinks, filter]);

    const handleZoomIn = () => setZoom(prev => Math.min(prev + 0.2, 2));
    const handleZoomOut = () => setZoom(prev => Math.max(prev - 0.2, 0.4));
    const handleReset = () => {
        setZoom(1);
        setPan({ x: 0, y: 0 });
    };

    const handleMouseDown = (e: React.MouseEvent) => {
        setIsDragging(true);
        setDragStart({ x: e.clientX - pan.x, y: e.clientY - pan.y });
    };

    const handleMouseMove = (e: React.MouseEvent) => {
        if (isDragging) {
            setPan({
                x: e.clientX - dragStart.x,
                y: e.clientY - dragStart.y,
            });
        }
    };

    const handleMouseUp = () => {
        setIsDragging(false);
    };

    const getNodePosition = useCallback((nodeId: string) => {
        const node = nodes.find(n => n.id === nodeId);
        return node ? { x: node.x + 125, y: node.y + 25 } : { x: 0, y: 0 };
    }, [nodes]);

    if (loading) {
        return (
            <div className={styles.graphContainer}>
                <div className={styles.loadingState}>
                    <Loader2 className={styles.spinIcon} size={32} />
                    <span>Загрузка графа...</span>
                </div>
            </div>
        );
    }

    if (requirements.length === 0) {
        return (
            <div className={styles.graphContainer}>
                <div className={styles.emptyState}>
                    <div className={styles.emptyIcon}>🔗</div>
                    <div className={styles.emptyTitle}>Нет данных для отображения</div>
                    <div className={styles.emptyDescription}>
                        Импортируйте требования для построения графа связей
                    </div>
                    {onBuildConnections && (
                        <button 
                            className={`${styles.button} ${styles.buttonAi}`}
                            onClick={onBuildConnections}
                            style={{ marginTop: '16px' }}
                        >
                            <Sparkles size={14} />
                            ИИ: извлечь требования
                        </button>
                    )}
                </div>
            </div>
        );
    }

    return (
        <div className={styles.graphContainer}>
            {/* Toolbar */}
            <div className={styles.graphToolbar}>
                <div className={styles.toolbarGroup}>
                    <button onClick={handleZoomIn} title="Увеличить">
                        <ZoomIn size={18} />
                    </button>
                    <button onClick={handleZoomOut} title="Уменьшить">
                        <ZoomOut size={18} />
                    </button>
                    <button onClick={handleReset} title="Сбросить">
                        <Maximize2 size={18} />
                    </button>
                    <span className={styles.zoomLevel}>{Math.round(zoom * 100)}%</span>
                </div>

                <div className={styles.toolbarGroup}>
                    <Filter size={16} />
                    <select
                        value={filter}
                        onChange={e => setFilter(e.target.value as 'all' | 'uncovered' | 'covered')}
                        className={styles.filterSelect}
                    >
                        <option value="all">Все требования</option>
                        <option value="covered">Покрытые</option>
                        <option value="uncovered">Непокрытые</option>
                    </select>
                </div>

                {onBuildConnections && (
                    <button className={styles.buildButton} onClick={onBuildConnections}>
                        <RefreshCw size={16} />
                        ИИ: построить связи
                    </button>
                )}
            </div>

            {/* Graph */}
            <div
                className={styles.graphCanvas}
                onMouseDown={handleMouseDown}
                onMouseMove={handleMouseMove}
                onMouseUp={handleMouseUp}
                onMouseLeave={handleMouseUp}
            >
                <svg
                    width="100%"
                    height="100%"
                    style={{
                        transform: `scale(${zoom}) translate(${pan.x / zoom}px, ${pan.y / zoom}px)`,
                        transformOrigin: '0 0',
                    }}
                >
                    {/* Edges */}
                    {edges.map(edge => {
                        const source = getNodePosition(edge.source);
                        const target = getNodePosition(edge.target);
                        const isHighlighted = hoveredNode === edge.source || hoveredNode === edge.target;
                        
                        return (
                            <g key={edge.id}>
                                <line
                                    x1={source.x}
                                    y1={source.y}
                                    x2={target.x}
                                    y2={target.y}
                                    stroke={LINK_COLORS[edge.linkType] || '#6b7280'}
                                    strokeWidth={isHighlighted ? 3 : 2}
                                    strokeOpacity={isHighlighted ? 1 : 0.6}
                                    strokeDasharray={edge.confidence < 70 ? '5,5' : undefined}
                                />
                                {/* Edge label */}
                                <text
                                    x={(source.x + target.x) / 2}
                                    y={(source.y + target.y) / 2 - 5}
                                    fontSize={10}
                                    fill={LINK_COLORS[edge.linkType] || '#6b7280'}
                                    textAnchor="middle"
                                >
                                    {edge.confidence}%
                                </text>
                            </g>
                        );
                    })}

                    {/* Nodes */}
                    {nodes.map(node => (
                        <g
                            key={node.id}
                            transform={`translate(${node.x}, ${node.y})`}
                            onClick={() => onNodeClick?.({ id: node.id, type: node.type })}
                            onMouseEnter={() => setHoveredNode(node.id)}
                            onMouseLeave={() => setHoveredNode(null)}
                            style={{ cursor: 'pointer' }}
                        >
                            {/* Node background */}
                            <rect
                                width={250}
                                height={50}
                                rx={8}
                                fill={node.type === 'requirement' ? '#1e3a5f' : '#1e293b'}
                                stroke={node.hasLinks ? '#3b82f6' : '#ef4444'}
                                strokeWidth={hoveredNode === node.id ? 2 : 1}
                            />
                            
                            {/* Status indicator */}
                            {node.status && (
                                <circle
                                    cx={12}
                                    cy={25}
                                    r={6}
                                    fill={STATUS_COLORS[node.status] || '#6b7280'}
                                />
                            )}

                            {/* Node type badge */}
                            <rect
                                x={24}
                                y={8}
                                width={node.type === 'requirement' ? 40 : 30}
                                height={14}
                                rx={3}
                                fill={node.type === 'requirement' ? '#3b82f6' : '#8b5cf6'}
                            />
                            <text
                                x={node.type === 'requirement' ? 44 : 39}
                                y={18}
                                fontSize={8}
                                fill="white"
                                textAnchor="middle"
                            >
                                {node.type === 'requirement' ? 'REQ' : 'TC'}
                            </text>

                            {/* Title */}
                            <text
                                x={24}
                                y={38}
                                fontSize={11}
                                fill="white"
                            >
                                {node.title.length > 30 ? `${node.title.slice(0, 30)}...` : node.title}
                            </text>

                            {/* No links indicator */}
                            {!node.hasLinks && (
                                <text
                                    x={230}
                                    y={30}
                                    fontSize={16}
                                    fill="#ef4444"
                                    textAnchor="middle"
                                >
                                    ⚠
                                </text>
                            )}
                        </g>
                    ))}

                    {/* Legend */}
                    <g transform="translate(20, 20)">
                        <rect width={150} height={100} rx={8} fill="rgba(0,0,0,0.8)" />
                        <text x={10} y={20} fontSize={12} fill="white" fontWeight="bold">
                            Типы связей
                        </text>
                        {Object.entries(LINK_COLORS).slice(0, 5).map(([type, color], index) => (
                            <g key={type} transform={`translate(10, ${35 + index * 15})`}>
                                <line x1={0} y1={0} x2={20} y2={0} stroke={color} strokeWidth={2} />
                                <text x={30} y={4} fontSize={10} fill="white">
                                    {type}
                                </text>
                            </g>
                        ))}
                    </g>
                </svg>
            </div>

            {/* Stats */}
            <div className={styles.graphStats}>
                <span>Требований: {nodes.filter(n => n.type === 'requirement').length}</span>
                <span>Тест-кейсов: {nodes.filter(n => n.type === 'testCase').length}</span>
                <span>Связей: {edges.length}</span>
            </div>
        </div>
    );
};
