import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useState,
} from 'react';
import { getPushEvaluatorResultsSummary } from './api';
import { PushButton } from './PushQualityPlatformUi';
import {
  requestPushEvaluatorGroupNavigation,
  PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
  type PushEvaluatorGroupNavigationDetail,
} from './pushQualityEvaluatorGroupNavigation';
import {
  summarizePushEvaluatorGroups,
  type PushEvaluatorGroupSummary,
} from './pushQualityEvaluatorGroups';
import {
  formatPushScore,
  formatPushScoreBadge,
  pushScoreTone,
} from './pushQualityFormatting';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';

type Props = {
  runId: string;
  targetSectionId: string;
};

type Point = {
  x: number;
  y: number;
};

const VIEWBOX_SIZE = 220;
const CENTER: Point = { x: VIEWBOX_SIZE / 2, y: VIEWBOX_SIZE / 2 };
const OUTER_RADIUS = 103;
const HEXAGON_VERTEX_COUNT = 6;
const INNER_RING_LEVELS = [0.2, 0.4, 0.6, 0.8] as const;
const REFERENCE_SECTOR_VERTEX_PAIRS = [
  [5, 0],
  [0, 1],
  [4, 5],
  [1, 2],
  [3, 4],
  [2, 3],
] as const;

const SCORE_GROUP_LAYOUT_ORDER = [
  'STRUCTURE',
  'LANGUAGE_STYLE',
  'MARKETING_BRAND',
  'CONTEXT_DATA',
  'PRESENTATION',
  'SAFETY_ETHICS',
] as const;

const scoreGroupLayoutPosition = new Map<string, number>(
  SCORE_GROUP_LAYOUT_ORDER.map((groupCode, index) => [groupCode, index]),
);

const clampRatio = (value: number | null): number => (
  typeof value === 'number' && Number.isFinite(value)
    ? Math.max(0, Math.min(1, value / 100))
    : 0
);

const outerVertices: Point[] = Array.from(
  { length: HEXAGON_VERTEX_COUNT },
  (_, index) => {
    const angle = (-90 + index * 60) * (Math.PI / 180);
    return {
      x: CENTER.x + OUTER_RADIUS * Math.cos(angle),
      y: CENTER.y + OUTER_RADIUS * Math.sin(angle),
    };
  },
);

const interpolate = (start: Point, end: Point, ratio: number): Point => ({
  x: start.x + (end.x - start.x) * ratio,
  y: start.y + (end.y - start.y) * ratio,
});

export const pointAlongScoreHexagon = (fraction: number): Point => {
  const normalized = ((fraction % 1) + 1) % 1;
  const edgePosition = normalized * HEXAGON_VERTEX_COUNT;
  const edgeIndex = Math.floor(edgePosition) % HEXAGON_VERTEX_COUNT;
  return interpolate(
    outerVertices[edgeIndex],
    outerVertices[(edgeIndex + 1) % HEXAGON_VERTEX_COUNT],
    edgePosition - Math.floor(edgePosition),
  );
};

const scaleFromCenter = (point: Point, ratio: number): Point => ({
  x: CENTER.x + (point.x - CENTER.x) * ratio,
  y: CENTER.y + (point.y - CENTER.y) * ratio,
});

const pointsAttribute = (points: Point[]): string => points
  .map(point => `${point.x.toFixed(2)},${point.y.toFixed(2)}`)
  .join(' ');

export const scoreHexagonSectorPoints = (
  index: number,
  score: number | null = 100,
): Point[] => {
  const pair = REFERENCE_SECTOR_VERTEX_PAIRS[index];
  if (!pair) return [CENTER, CENTER, CENTER];
  const ratio = clampRatio(score);
  return [
    CENTER,
    scaleFromCenter(outerVertices[pair[0]], ratio),
    scaleFromCenter(outerVertices[pair[1]], ratio),
  ];
};

const filledSectorPoints = (
  index: number,
  score: number | null,
): Point[] => scoreHexagonSectorPoints(index, score);

const ringPoints = (ratio: number): string => pointsAttribute(
  outerVertices.map(point => scaleFromCenter(point, ratio)),
);

const groupAccessibleName = (group: PushEvaluatorGroupSummary): string => {
  const score = group.averageScore === null
    ? 'оценка недоступна'
    : `средняя оценка ${formatPushScore(group.averageScore)} из 100`;
  return `${group.label}: ${score}, проверок ${group.evaluatorCount}`;
};

const russianCount = (
  count: number,
  one: string,
  few: string,
  many: string,
): string => {
  const remainder100 = Math.abs(count) % 100;
  const remainder10 = remainder100 % 10;
  const form = remainder100 >= 11 && remainder100 <= 14
    ? many
    : remainder10 === 1
      ? one
      : remainder10 >= 2 && remainder10 <= 4
        ? few
        : many;
  return `${count.toLocaleString('ru-RU')} ${form}`;
};

const scrollToSection = (sectionId: string): void => {
  const target = document.getElementById(sectionId);
  if (!target) return;
  const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)')
    .matches ?? false;
  target.scrollIntoView({
    behavior: reduceMotion ? 'auto' : 'smooth',
    block: 'start',
  });
};

export const PushScoreGroupHexagon: React.FC<Props> = ({
  runId,
  targetSectionId,
}) => {
  const headingId = useId();
  const descriptionId = useId();
  const [activeGroupCode, setActiveGroupCode] = useState<string | null>(null);
  const [highlightedGroupCode, setHighlightedGroupCode] = useState<string | null>(
    null,
  );
  const query = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(runId),
    queryFn: () => getPushEvaluatorResultsSummary(runId),
    retry: false,
    ...pushIdentityQuery,
  });
  const groups = useMemo(() => {
    if (!query.data) return [];
    return [...summarizePushEvaluatorGroups(
      query.data.items,
      { includeEmpty: true },
    )].sort((left, right) => (
      (scoreGroupLayoutPosition.get(left.groupCode) ?? Number.MAX_SAFE_INTEGER)
      - (scoreGroupLayoutPosition.get(right.groupCode) ?? Number.MAX_SAFE_INTEGER)
    ));
  }, [query.data?.items]);
  const activeGroup = useMemo(
    () => groups.find(group => group.groupCode === activeGroupCode) ?? null,
    [activeGroupCode, groups],
  );
  const totalEvaluators = query.data?.totalEvaluators
    ?? groups.reduce((total, group) => total + group.evaluatorCount, 0);

  useEffect(() => {
    setActiveGroupCode(null);
    setHighlightedGroupCode(null);
  }, [runId]);

  useEffect(() => {
    const handleNavigation = (event: Event) => {
      const detail = (event as CustomEvent<PushEvaluatorGroupNavigationDetail>)
        .detail;
      if (detail?.runId !== runId) return;
      setActiveGroupCode(detail.groupCode);
    };
    window.addEventListener(PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT, handleNavigation);
    return () => window.removeEventListener(
      PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
      handleNavigation,
    );
  }, [runId]);

  const chooseGroup = useCallback((groupCode: string | null) => {
    const nextGroupCode = groupCode === activeGroupCode ? null : groupCode;
    requestPushEvaluatorGroupNavigation({
      runId,
      groupCode: nextGroupCode,
    });
    if (typeof window !== 'undefined') {
      const nextUrl = new URL(window.location.href);
      nextUrl.hash = targetSectionId;
      window.history.replaceState(
        window.history.state,
        '',
        `${nextUrl.pathname}${nextUrl.search}${nextUrl.hash}`,
      );
      window.requestAnimationFrame(() => scrollToSection(targetSectionId));
    }
  }, [activeGroupCode, runId, targetSectionId]);

  return (
    <section
      className={`${styles.runSummarySection} ${styles.scoreGroupHexagonSection}`}
      aria-labelledby={headingId}
      aria-describedby={descriptionId}
      data-score-group-hexagon="true"
    >
      <div className={styles.scoreGroupHexagonHeading}>
        <div>
          <h3 id={headingId}>Качество по группам</h3>
          <p id={descriptionId}>
            {russianCount(groups.length, 'группа', 'группы', 'групп')} ·{' '}
            {russianCount(
              totalEvaluators,
              'проверка',
              'проверки',
              'проверок',
            )}
          </p>
        </div>
      </div>

      {query.isLoading && (
        <p className={styles.scoreGroupHexagonState} role="status">
          Загружаем оценки групп…
        </p>
      )}
      {query.isError && !query.data && (
        <p className={styles.scoreGroupHexagonState} role="alert">
          Не удалось загрузить оценки групп
        </p>
      )}
      {query.data && totalEvaluators === 0 && (
        <p className={styles.scoreGroupHexagonState}>
          Для этого аудита пока нет рассчитанных групп
        </p>
      )}

      {groups.length === HEXAGON_VERTEX_COUNT && totalEvaluators > 0 && (
        <>
          <div className={styles.scoreGroupHexagonRadar}>
            <svg
              className={styles.scoreGroupHexagonChart}
              viewBox={`0 0 ${VIEWBOX_SIZE} ${VIEWBOX_SIZE}`}
              role="img"
              aria-label="Гексагон качества: 6 групп проверок"
            >
              <polygon
                className={styles.scoreGroupHexagonBackdropBase}
                data-score-layer="backdrop-base"
                points={ringPoints(1)}
              />
              {INNER_RING_LEVELS.map(level => (
                <polygon
                  key={`backdrop-grid-${level}`}
                  className={styles.scoreGroupHexagonBackdropGrid}
                  data-score-layer="backdrop-grid"
                  points={ringPoints(level)}
                />
              ))}
              {outerVertices.map((point, index) => (
                <line
                  key={`backdrop-axis-${index}`}
                  className={styles.scoreGroupHexagonBackdropAxis}
                  data-score-layer="backdrop-axis"
                  x1={CENTER.x}
                  y1={CENTER.y}
                  x2={point.x}
                  y2={point.y}
                />
              ))}

              <polygon
                className={styles.scoreGroupHexagonForegroundBase}
                data-score-layer="foreground-base"
                points={ringPoints(1)}
              />
              <polygon
                className={styles.scoreGroupHexagonOutline}
                data-score-layer="outline"
                points={ringPoints(1)}
              />
              {INNER_RING_LEVELS.map(level => (
                <polygon
                  key={`foreground-grid-${level}`}
                  className={styles.scoreGroupHexagonGrid}
                  data-score-layer="foreground-grid"
                  points={ringPoints(level)}
                />
              ))}
              <g data-score-layer="sectors">
                {groups.map((group, index) => {
                  const dimmed = highlightedGroupCode !== null
                    && highlightedGroupCode !== group.groupCode;
                  const highlighted = highlightedGroupCode === group.groupCode;
                  const selected = activeGroupCode === group.groupCode;
                  const interactive = group.evaluatorCount > 0;
                  return (
                    <polygon
                      key={group.groupCode}
                      className={styles.scoreGroupHexagonFill}
                      data-score-sector="true"
                      data-group-code={group.groupCode}
                      data-tone={pushScoreTone(group.averageScore)}
                      data-dimmed={dimmed || undefined}
                      data-highlighted={highlighted || undefined}
                      data-selected={selected || undefined}
                      data-interactive={interactive || undefined}
                      role={interactive ? 'button' : undefined}
                      tabIndex={interactive ? 0 : -1}
                      aria-label={interactive
                        ? `Сектор: ${groupAccessibleName(group)}`
                        : undefined}
                      aria-pressed={interactive ? selected : undefined}
                      points={pointsAttribute(filledSectorPoints(
                        index,
                        group.averageScore,
                      ))}
                      onMouseEnter={() => interactive
                        && setHighlightedGroupCode(group.groupCode)}
                      onMouseLeave={() => interactive
                        && setHighlightedGroupCode(null)}
                      onFocus={() => interactive
                        && setHighlightedGroupCode(group.groupCode)}
                      onBlur={() => interactive && setHighlightedGroupCode(null)}
                      onClick={() => interactive && chooseGroup(group.groupCode)}
                      onKeyDown={(event) => {
                        if (!interactive || (event.key !== 'Enter' && event.key !== ' ')) {
                          return;
                        }
                        event.preventDefault();
                        chooseGroup(group.groupCode);
                      }}
                    />
                  );
                })}
              </g>
              {outerVertices.map((point, index) => (
                <line
                  key={`foreground-axis-${index}`}
                  className={styles.scoreGroupHexagonAxis}
                  data-score-layer="foreground-axis"
                  x1={CENTER.x}
                  y1={CENTER.y}
                  x2={point.x}
                  y2={point.y}
                />
              ))}
            </svg>

            <div
              className={styles.scoreGroupHexagonLabels}
              aria-label="Группы проверок"
            >
              {groups.map((group, index) => {
                const dimmed = highlightedGroupCode !== null
                  && highlightedGroupCode !== group.groupCode;
                const highlighted = highlightedGroupCode === group.groupCode;
                const selected = activeGroupCode === group.groupCode;
                const score = formatPushScoreBadge(group.averageScore);
                const scoreParts = score.match(/^([^.,]+)([.,].+)$/);
                return (
                  <PushButton
                    key={group.groupCode}
                    type="button"
                    appearance="transparent"
                    className={styles.scoreGroupHexagonLabel}
                    data-score-label="true"
                    data-side={index % 2 === 0 ? 'left' : 'right'}
                    data-row={Math.floor(index / 2)}
                    data-dimmed={dimmed || undefined}
                    data-highlighted={highlighted || undefined}
                    data-selected={selected || undefined}
                    data-revealed={highlighted || selected || undefined}
                    aria-pressed={selected}
                    aria-label={groupAccessibleName(group)}
                    title={groupAccessibleName(group)}
                    disabled={group.evaluatorCount === 0}
                    onMouseEnter={() => setHighlightedGroupCode(group.groupCode)}
                    onMouseLeave={() => setHighlightedGroupCode(null)}
                    onFocus={() => setHighlightedGroupCode(group.groupCode)}
                    onBlur={() => setHighlightedGroupCode(null)}
                    onClick={() => chooseGroup(group.groupCode)}
                  >
                    <span className={styles.scoreGroupHexagonLabelText}>
                      {group.chartLabel}
                    </span>
                    <span className={styles.scoreGroupHexagonLabelScore}>
                      {scoreParts ? (
                        <>
                          <span>{scoreParts[1]}</span>
                          <span className={styles.scoreGroupHexagonLabelFraction}>
                            {scoreParts[2]}
                          </span>
                        </>
                      ) : score}
                    </span>
                  </PushButton>
                );
              })}
            </div>
          </div>

          <div className={styles.scoreGroupHexagonSelection} aria-live="polite">
            {activeGroup ? (
              <>
                <span>
                  <strong>{activeGroup.label}</strong>
                  {' · '}{formatPushScore(activeGroup.averageScore, 'Нет оценки')}
                  {activeGroup.averageScore === null ? '' : ' из 100'}
                </span>
                <PushButton
                  type="button"
                  appearance="transparent"
                  onClick={() => chooseGroup(activeGroup.groupCode)}
                >
                  Все группы
                </PushButton>
              </>
            ) : (
              <span>
                Наведите на группу, чтобы увидеть оценку. Нажмите, чтобы
                отфильтровать таблицу «Проверки».
              </span>
            )}
          </div>
        </>
      )}
    </section>
  );
};
