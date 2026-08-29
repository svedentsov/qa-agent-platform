import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Move, ShieldAlert } from 'lucide-react';
import { MetricRelationEdgeDto, MetricRelationNodeDto } from '../../types';
import { formatScore } from '../../utils';
import { metricNameLabel, relationTypeLabel } from '../../metricRelationLabels';
import { StatusPill } from '../atoms/StatusPill';
import styles from '../../styles/AgentOpsGovernance.module.css';
import { Button } from '../../../../../components';
import { cspClassName } from '../../../../../security/cspDynamicStyles';

interface MetricRelationsGraphProps {
  nodes: MetricRelationNodeDto[];
  edges: MetricRelationEdgeDto[];
  selectedRelationId?: string | null;
  onSelectRelation: (sourceMetricCode: string, targetMetricCode: string) => void;
}

interface NodePosition {
  x: number;
  y: number;
}

interface GraphLayout {
  width: number;
  height: number;
  positions: Map<string, NodePosition>;
}

interface DragState {
  metricCode: string;
  pointerId: number;
  startPointerX: number;
  startPointerY: number;
  startNodeX: number;
  startNodeY: number;
  moved: boolean;
}

interface EdgeGeometry {
  pathD: string;
  labelPosition: NodePosition;
}

const NODE_WIDTH = 172;
const NODE_HEIGHT = 96;
const HORIZONTAL_PADDING = 56;
const VERTICAL_PADDING = 48;
const COLUMN_GAP = 232;
const ROW_GAP = 132;
const MAX_DEPTH = 4;
const EDGE_LANE_STEP = 9;
const DRAG_THRESHOLD = 4;

const relationEdgeClass = (relationType: string): string => {
  if (relationType === 'positive') {
    return styles.graphEdgePositive;
  }
  if (relationType === 'negative') {
    return styles.graphEdgeNegative;
  }
  return styles.graphEdgeNeutral;
};

const relationBadgeClass = (relationType: string): string => {
  if (relationType === 'positive') {
    return styles.relationBadgePositive;
  }
  if (relationType === 'negative') {
    return styles.relationBadgeNegative;
  }
  return styles.relationBadgeNeutral;
};

const buildNodeLayout = (
  nodes: MetricRelationNodeDto[],
  edges: MetricRelationEdgeDto[],
  minWidth = 0
): GraphLayout => {
  const positions = new Map<string, NodePosition>();
  const nodeCodes = new Set(nodes.map((node) => node.metricCode));
  const depthByCode = new Map(nodes.map((node) => [node.metricCode, 0]));
  const degreeByCode = new Map(nodes.map((node) => [node.metricCode, 0]));

  edges.forEach((edge) => {
    if (!nodeCodes.has(edge.sourceMetricCode) || !nodeCodes.has(edge.targetMetricCode)) {
      return;
    }
    degreeByCode.set(edge.sourceMetricCode, (degreeByCode.get(edge.sourceMetricCode) ?? 0) + 1);
    degreeByCode.set(edge.targetMetricCode, (degreeByCode.get(edge.targetMetricCode) ?? 0) + 1);
  });

  for (let iteration = 0; iteration < nodes.length; iteration += 1) {
    let changed = false;
    edges.forEach((edge) => {
      if (!nodeCodes.has(edge.sourceMetricCode) || !nodeCodes.has(edge.targetMetricCode)) {
        return;
      }
      const sourceDepth = depthByCode.get(edge.sourceMetricCode) ?? 0;
      const targetDepth = depthByCode.get(edge.targetMetricCode) ?? 0;
      const nextDepth = Math.min(MAX_DEPTH, sourceDepth + 1);
      if (nextDepth > targetDepth) {
        depthByCode.set(edge.targetMetricCode, nextDepth);
        changed = true;
      }
    });
    if (!changed) {
      break;
    }
  }

  const layers = new Map<number, MetricRelationNodeDto[]>();
  nodes.forEach((node) => {
    const depth = depthByCode.get(node.metricCode) ?? 0;
    layers.set(depth, [...(layers.get(depth) ?? []), node]);
  });

  layers.forEach((layerNodes) => {
    layerNodes.sort((left, right) => {
      const degreeDiff = (degreeByCode.get(right.metricCode) ?? 0) - (degreeByCode.get(left.metricCode) ?? 0);
      if (degreeDiff !== 0) {
        return degreeDiff;
      }
      return metricNameLabel(left.metricCode, left.metricName).localeCompare(
        metricNameLabel(right.metricCode, right.metricName),
        'ru'
      );
    });
  });

  const maxDepth = Math.max(0, ...Array.from(layers.keys()));
  const maxRows = Math.max(1, ...Array.from(layers.values()).map((layerNodes) => layerNodes.length));
  const baseWidth = HORIZONTAL_PADDING * 2 + NODE_WIDTH + maxDepth * COLUMN_GAP;
  const width = Math.max(720, minWidth, baseWidth);
  const height = Math.max(430, VERTICAL_PADDING * 2 + NODE_HEIGHT + Math.max(0, maxRows - 1) * ROW_GAP + 70);
  const columnGap = maxDepth === 0
    ? 0
    : Math.max(COLUMN_GAP, (width - HORIZONTAL_PADDING * 2 - NODE_WIDTH) / maxDepth);

  layers.forEach((layerNodes, depth) => {
    const x = maxDepth === 0
      ? width / 2
      : HORIZONTAL_PADDING + NODE_WIDTH / 2 + depth * columnGap;
    const layerHeight = NODE_HEIGHT + Math.max(0, layerNodes.length - 1) * ROW_GAP;
    const startY = Math.max(
      VERTICAL_PADDING + NODE_HEIGHT / 2,
      (height - 44 - layerHeight) / 2 + NODE_HEIGHT / 2
    );

    layerNodes.forEach((node, index) => {
      positions.set(node.metricCode, {
        x,
        y: startY + index * ROW_GAP,
      });
    });
  });

  return { width, height, positions };
};

const useObservedWidth = () => {
  const ref = useRef<HTMLDivElement | null>(null);
  const [width, setWidth] = useState(0);

  useEffect(() => {
    const element = ref.current;
    if (!element) {
      return undefined;
    }

    const updateWidth = (nextWidth: number) => {
      const roundedWidth = Math.max(0, Math.floor(nextWidth));
      setWidth((currentWidth) => currentWidth === roundedWidth ? currentWidth : roundedWidth);
    };
    const readWidth = () => updateWidth(element.clientWidth);

    readWidth();

    if (typeof ResizeObserver === 'undefined') {
      window.addEventListener('resize', readWidth);
      return () => window.removeEventListener('resize', readWidth);
    }

    const observer = new ResizeObserver((entries) => {
      updateWidth(entries[0]?.contentRect.width ?? element.clientWidth);
    });
    observer.observe(element);

    return () => observer.disconnect();
  }, []);

  return { ref, width };
};

const clampNodePosition = (position: NodePosition, layout: GraphLayout): NodePosition => ({
  x: Math.min(Math.max(position.x, NODE_WIDTH / 2 + 12), layout.width - NODE_WIDTH / 2 - 12),
  y: Math.min(Math.max(position.y, NODE_HEIGHT / 2 + 12), layout.height - NODE_HEIGHT / 2 - 12),
});

const cubicPoint = (
  start: NodePosition,
  controlStart: NodePosition,
  controlEnd: NodePosition,
  end: NodePosition,
  t: number
): NodePosition => {
  const oneMinusT = 1 - t;
  return {
    x: oneMinusT ** 3 * start.x
      + 3 * oneMinusT ** 2 * t * controlStart.x
      + 3 * oneMinusT * t ** 2 * controlEnd.x
      + t ** 3 * end.x,
    y: oneMinusT ** 3 * start.y
      + 3 * oneMinusT ** 2 * t * controlStart.y
      + 3 * oneMinusT * t ** 2 * controlEnd.y
      + t ** 3 * end.y,
  };
};

const buildEdgeGeometry = (source: NodePosition, target: NodePosition, index: number): EdgeGeometry => {
  const forward = target.x >= source.x;
  const direction = forward ? 1 : -1;
  const laneOffset = ((index % 7) - 3) * EDGE_LANE_STEP;
  const sourceX = source.x + direction * (NODE_WIDTH / 2 - 4);
  const targetX = target.x - direction * (NODE_WIDTH / 2 - 4);
  const sourceY = source.y + laneOffset;
  const targetY = target.y - laneOffset;
  const distanceX = Math.abs(targetX - sourceX);

  if (distanceX < 72) {
    const loopX = sourceX + direction * (86 + Math.abs(laneOffset));
    const start = { x: sourceX, y: sourceY };
    const controlStart = { x: loopX, y: sourceY };
    const controlEnd = { x: loopX, y: targetY };
    const end = { x: targetX, y: targetY };
    const labelPosition = cubicPoint(start, controlStart, controlEnd, end, 0.5);

    return {
      pathD: [
        `M ${sourceX} ${sourceY}`,
        `C ${loopX} ${sourceY}, ${loopX} ${targetY}, ${targetX} ${targetY}`,
      ].join(' '),
      labelPosition: { x: labelPosition.x, y: labelPosition.y - 12 },
    };
  }

  const controlOffset = Math.max(76, distanceX * 0.42);
  const start = { x: sourceX, y: sourceY };
  const controlStart = { x: sourceX + direction * controlOffset, y: sourceY };
  const controlEnd = { x: targetX - direction * controlOffset, y: targetY };
  const end = { x: targetX, y: targetY };
  const labelPosition = cubicPoint(start, controlStart, controlEnd, end, 0.5);

  return {
    pathD: [
      `M ${sourceX} ${sourceY}`,
      `C ${controlStart.x} ${controlStart.y}, ${controlEnd.x} ${controlEnd.y}, ${targetX} ${targetY}`,
    ].join(' '),
    labelPosition: { x: labelPosition.x, y: labelPosition.y - 12 },
  };
};

export const MetricRelationsGraph: React.FC<MetricRelationsGraphProps> = ({
  nodes,
  edges,
  selectedRelationId,
  onSelectRelation,
}) => {
  const { ref: graphScrollRef, width: graphScrollWidth } = useObservedWidth();
  const dragStateRef = useRef<DragState | null>(null);
  const mouseDragCleanupRef = useRef<(() => void) | null>(null);
  const suppressedClickMetricRef = useRef<string | null>(null);
  const [customPositions, setCustomPositions] = useState<Map<string, NodePosition>>(() => new Map());
  const [draggedMetricCode, setDraggedMetricCode] = useState<string | null>(null);
  const layout = useMemo(() => buildNodeLayout(nodes, edges, graphScrollWidth), [edges, graphScrollWidth, nodes]);
  const nodeCodeKey = useMemo(() => nodes.map((node) => node.metricCode).sort().join('|'), [nodes]);
  const positions = useMemo(() => {
    const nextPositions = new Map(layout.positions);
    customPositions.forEach((position, metricCode) => {
      if (nextPositions.has(metricCode)) {
        nextPositions.set(metricCode, clampNodePosition(position, layout));
      }
    });
    return nextPositions;
  }, [customPositions, layout]);
  const edgeKeysByNode = useMemo(() => {
    const map = new Map<string, MetricRelationEdgeDto>();
    edges.forEach((edge) => {
      if (!map.has(edge.sourceMetricCode)) {
        map.set(edge.sourceMetricCode, edge);
      }
      if (!map.has(edge.targetMetricCode)) {
        map.set(edge.targetMetricCode, edge);
      }
    });
    return map;
  }, [edges]);

  useEffect(() => {
    const allowedCodes = new Set(nodeCodeKey ? nodeCodeKey.split('|') : []);
    setCustomPositions((currentPositions) => {
      const nextPositions = new Map(
        Array.from(currentPositions.entries()).filter(([metricCode]) => allowedCodes.has(metricCode))
      );
      return nextPositions.size === currentPositions.size ? currentPositions : nextPositions;
    });
  }, [nodeCodeKey]);

  useEffect(() => () => {
    mouseDragCleanupRef.current?.();
  }, []);

  const startNodeDrag = (
    metricCode: string,
    position: NodePosition,
    clientX: number,
    clientY: number,
    pointerId = -1
  ) => {
    dragStateRef.current = {
      metricCode,
      pointerId,
      startPointerX: clientX,
      startPointerY: clientY,
      startNodeX: position.x,
      startNodeY: position.y,
      moved: false,
    };
    setDraggedMetricCode(metricCode);
  };

  const updateNodeDrag = (clientX: number, clientY: number): boolean => {
    const dragState = dragStateRef.current;
    if (!dragState) {
      return false;
    }

    const deltaX = clientX - dragState.startPointerX;
    const deltaY = clientY - dragState.startPointerY;
    const moved = dragState.moved || Math.abs(deltaX) > DRAG_THRESHOLD || Math.abs(deltaY) > DRAG_THRESHOLD;

    if (!moved) {
      return false;
    }

    dragStateRef.current = { ...dragState, moved: true };
    const nextPosition = clampNodePosition({
      x: dragState.startNodeX + deltaX,
      y: dragState.startNodeY + deltaY,
    }, layout);

    setCustomPositions((currentPositions) => {
      const nextPositions = new Map(currentPositions);
      nextPositions.set(dragState.metricCode, nextPosition);
      return nextPositions;
    });

    return true;
  };

  const finishNodeDrag = () => {
    const dragState = dragStateRef.current;
    if (!dragState) {
      return;
    }

    if (dragState.moved) {
      suppressedClickMetricRef.current = dragState.metricCode;
    }

    dragStateRef.current = null;
    setDraggedMetricCode(null);
  };

  const handleNodePointerDown = (
    event: React.PointerEvent<HTMLButtonElement>,
    metricCode: string,
    position: NodePosition
  ) => {
    if (event.button !== 0) {
      return;
    }

    startNodeDrag(metricCode, position, event.clientX, event.clientY, event.pointerId);
    event.currentTarget.setPointerCapture?.(event.pointerId);
  };

  const handleNodePointerMove = (event: React.PointerEvent<HTMLButtonElement>, metricCode: string) => {
    const dragState = dragStateRef.current;
    if (!dragState || dragState.metricCode !== metricCode || dragState.pointerId !== event.pointerId) {
      return;
    }

    if (updateNodeDrag(event.clientX, event.clientY)) {
      event.preventDefault();
    }
  };

  const handleNodePointerRelease = (event: React.PointerEvent<HTMLButtonElement>, metricCode: string) => {
    const dragState = dragStateRef.current;
    if (!dragState || dragState.metricCode !== metricCode || dragState.pointerId !== event.pointerId) {
      return;
    }

    const moved = dragState.moved;
    event.currentTarget.releasePointerCapture?.(event.pointerId);
    finishNodeDrag();
    if (moved) {
      event.preventDefault();
    }
  };

  const handleNodeMouseDown = (
    event: React.MouseEvent<HTMLButtonElement>,
    metricCode: string,
    position: NodePosition
  ) => {
    if (event.button !== 0) {
      return;
    }

    if (!dragStateRef.current) {
      startNodeDrag(metricCode, position, event.clientX, event.clientY);
    } else if (dragStateRef.current.metricCode !== metricCode) {
      return;
    }

    const handleMouseMove = (moveEvent: MouseEvent) => {
      if (updateNodeDrag(moveEvent.clientX, moveEvent.clientY)) {
        moveEvent.preventDefault();
      }
    };
    const handleMouseUp = (upEvent: MouseEvent) => {
      const moved = dragStateRef.current?.moved ?? false;
      finishNodeDrag();
      mouseDragCleanupRef.current?.();
      if (moved) {
        upEvent.preventDefault();
      }
    };
    const cleanup = () => {
      document.removeEventListener('mousemove', handleMouseMove);
      document.removeEventListener('mouseup', handleMouseUp);
      mouseDragCleanupRef.current = null;
    };

    mouseDragCleanupRef.current?.();
    mouseDragCleanupRef.current = cleanup;
    document.addEventListener('mousemove', handleMouseMove);
    document.addEventListener('mouseup', handleMouseUp);
  };

  if (nodes.length === 0) {
    return <div className={styles.emptyState}>Для выбранных фильтров нет описаний связей.</div>;
  }

  return (
    <div ref={graphScrollRef} className={styles.graphScroll}>
      <div
        className={cspClassName({ width: layout.width, height: layout.height }, styles.metricGraph)}
        aria-label="Граф связей метрик"
      >
        <svg className={styles.graphSvg} viewBox={`0 0 ${layout.width} ${layout.height}`} preserveAspectRatio="xMidYMid meet">
          {edges.map((edge, index) => {
            const source = positions.get(edge.sourceMetricCode);
            const target = positions.get(edge.targetMetricCode);
            if (!source || !target) {
              return null;
            }
            const isSelected = selectedRelationId === edge.relationId;
            const edgeGeometry = buildEdgeGeometry(source, target, index);
            const edgeClassName = [
              styles.graphEdge,
              relationEdgeClass(edge.relationType),
              edge.influenceType === 'indirect' ? styles.graphEdgeIndirect : '',
              isSelected ? styles.graphEdgeSelected : '',
            ].filter(Boolean).join(' ');

            return (
              <g
                key={edge.relationId}
                role="button"
                tabIndex={0}
                aria-label={`${metricNameLabel(edge.sourceMetricCode, edge.sourceMetricName)} влияет на ${metricNameLabel(edge.targetMetricCode, edge.targetMetricName)}. Сила влияния ${edge.strength.toFixed(2)}`}
                onClick={() => onSelectRelation(edge.sourceMetricCode, edge.targetMetricCode)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter' || event.key === ' ') {
                    event.preventDefault();
                    onSelectRelation(edge.sourceMetricCode, edge.targetMetricCode);
                  }
                }}
              >
                <path
                  className={styles.graphEdgeHitbox}
                  d={edgeGeometry.pathD}
                />
                <path
                  className={edgeClassName}
                  d={edgeGeometry.pathD}
                />
                <text
                  className={`${styles.graphEdgeLabel} ${isSelected ? styles.graphEdgeLabelSelected : ''}`}
                  x={edgeGeometry.labelPosition.x}
                  y={edgeGeometry.labelPosition.y}
                  textAnchor="middle"
                  dominantBaseline="central"
                  aria-hidden="true"
                >
                  {edge.strength.toFixed(2)}
                </text>
              </g>
            );
          })}
        </svg>

        {nodes.map((node) => {
          const position = positions.get(node.metricCode) ?? { x: 50, y: 50 };
          const relatedEdge = edgeKeysByNode.get(node.metricCode);
          const isSelected = relatedEdge?.relationId === selectedRelationId;
          const score = node.normalizedScore ?? node.rawValue;
          const isDragging = draggedMetricCode === node.metricCode;

          return (
            <Button
              key={node.metricCode}
              type="button"
              data-button-height="auto"
              title="Перетащить карточку"
              className={cspClassName({
                left: `${position.x}px`,
                top: `${position.y}px`,
                borderColor: node.groupColor ?? undefined,
              }, `${styles.graphNode} ${isSelected ? styles.graphNodeSelected : ''} ${isDragging ? styles.graphNodeDragging : ''}`)}
              onPointerDown={(event) => handleNodePointerDown(event, node.metricCode, position)}
              onPointerMove={(event) => handleNodePointerMove(event, node.metricCode)}
              onPointerUp={(event) => handleNodePointerRelease(event, node.metricCode)}
              onPointerCancel={(event) => handleNodePointerRelease(event, node.metricCode)}
              onMouseDown={(event) => handleNodeMouseDown(event, node.metricCode, position)}
              onClick={() => {
                if (suppressedClickMetricRef.current === node.metricCode) {
                  suppressedClickMetricRef.current = null;
                  return;
                }
                if (relatedEdge) {
                  onSelectRelation(relatedEdge.sourceMetricCode, relatedEdge.targetMetricCode);
                }
              }}
            >
              <span className={styles.graphNodeDragHint} aria-hidden="true">
                <Move size={12} />
              </span>
              <span className={styles.graphNodeTitle}>{metricNameLabel(node.metricCode, node.metricName)}</span>
              <span className={styles.metricCode}>{node.metricCode}</span>
              <span className={styles.graphNodeMeta}>
                <span>{formatScore(score, 2)}</span>
                {node.hardGate ? <ShieldAlert size={13} /> : null}
                <StatusPill value={node.status ?? 'no_data'} />
              </span>
            </Button>
          );
        })}

        <div className={styles.graphLegend}>
          <span className={relationBadgeClass('positive')}>{relationTypeLabel('positive')}</span>
          <span className={relationBadgeClass('negative')}>{relationTypeLabel('negative')}</span>
          <span className={relationBadgeClass('neutral')}>{relationTypeLabel('neutral')}</span>
          <span className={styles.graphLegendHint}>пунктир - косвенное влияние</span>
        </div>
      </div>
    </div>
  );
};
