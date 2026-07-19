import React, { useRef, useState } from 'react';
import { AlertTriangle, CheckCircle2, FileSearch, RefreshCw, XCircle } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  J4FindingMaterialContentView,
  J4FindingReviewPauseView,
  J4FindingVerdict,
  QaAssistantClient,
  QaAssistantScope,
} from './types';
import styles from './QaAssistantPanel.module.css';

interface J4FindingReviewPanelProps {
  scope: QaAssistantScope;
  assistantRunId: string;
  pause: J4FindingReviewPauseView;
  client: QaAssistantClient;
  disabled?: boolean;
  onPauseChange(view: J4FindingReviewPauseView): void;
  onError(message: string): void;
}

interface FindingInput {
  note: string;
  reproducedByHuman: boolean;
}

interface PendingDecision {
  fingerprint: string;
  decisionId: string;
  idempotencyKey: string;
}

const exactPause = (
  view: J4FindingReviewPauseView,
  expected: J4FindingReviewPauseView,
  scope: QaAssistantScope,
  assistantRunId: string,
) => {
  if (view.pauseId !== expected.pauseId
    || view.packageId !== expected.packageId
    || view.packageHash !== expected.packageHash
    || view.runHash !== expected.runHash
    || view.workspaceId !== scope.workspaceId
    || view.assistantRunId !== assistantRunId) {
    throw new Error('Сервер вернул решения для другого исследования интерфейса');
  }
  const expectedIds = expected.findings.map((finding) => finding.findingId).sort().join('|');
  const actualIds = view.findings.map((finding) => finding.findingId).sort().join('|');
  if (expectedIds !== actualIds) {
    throw new Error('Сервер изменил неизменяемый набор найденных проблем');
  }
  return view;
};

const materialText = (content: J4FindingMaterialContentView) => {
  const binary = atob(content.base64Content);
  const bytes = Uint8Array.from(binary, (character) => character.charCodeAt(0));
  return new TextDecoder('utf-8', { fatal: true }).decode(bytes);
};

export const J4FindingReviewPanel: React.FC<J4FindingReviewPanelProps> = ({
  scope,
  assistantRunId,
  pause,
  client,
  disabled = false,
  onPauseChange,
  onError,
}) => {
  const [inputs, setInputs] = useState<Record<string, FindingInput>>({});
  const [pending, setPending] = useState('');
  const [materials, setMaterials] = useState<Record<string, J4FindingMaterialContentView>>({});
  const pendingDecisions = useRef<Record<string, PendingDecision>>({});
  const reviewReady = pause.reviewState === 'PENDING' && pause.taskStatus === 'WAITING_APPROVAL';

  const inputFor = (findingId: string): FindingInput => inputs[findingId] || {
    note: '', reproducedByHuman: false,
  };

  const changeInput = (findingId: string, patch: Partial<FindingInput>) => {
    setInputs((current) => ({
      ...current,
      [findingId]: { ...inputFor(findingId), ...patch },
    }));
    onError('');
  };

  const decide = async (findingId: string, verdict: J4FindingVerdict) => {
    const input = inputFor(findingId);
    if (!input.note.trim()) {
      onError('Добавьте краткое пояснение к решению по находке');
      return;
    }
    if (verdict === 'CONFIRMED' && !input.reproducedByHuman) {
      onError('Подтверждать можно только проблему, которую проверяющий воспроизвёл вручную');
      return;
    }
    const fingerprint = [pause.pauseId, findingId, verdict,
      input.reproducedByHuman, input.note.trim()].join('|');
    let exact = pendingDecisions.current[findingId];
    if (!exact || exact.fingerprint !== fingerprint) {
      exact = {
        fingerprint,
        decisionId: uuidv4(),
        idempotencyKey: `j4-finding-decision-${uuidv4()}`,
      };
      pendingDecisions.current[findingId] = exact;
    }
    setPending(`decision:${findingId}`);
    onError('');
    try {
      const result = await client.decideJ4Finding(
        scope, pause.pauseId, findingId, exact.decisionId,
        {
          verdict,
          reproducedByHuman: input.reproducedByHuman,
          note: input.note.trim(),
          idempotencyKey: exact.idempotencyKey,
        },
      );
      onPauseChange(exactPause(result, pause, scope, assistantRunId));
      delete pendingDecisions.current[findingId];
    } catch (failure) {
      onError(failure instanceof Error ? failure.message : 'Решение по находке не сохранено');
    } finally {
      setPending('');
    }
  };

  const loadMaterial = async (artifactId: string, expectedHash: string) => {
    setPending(`material:${artifactId}`);
    onError('');
    try {
      const content = await client.loadJ4FindingMaterial(scope, pause.pauseId, artifactId);
      if (content.artifactId !== artifactId || content.contentHash !== expectedHash) {
        throw new Error('Сервер вернул другой материал находки');
      }
      setMaterials((current) => ({ ...current, [artifactId]: content }));
    } catch (failure) {
      onError(failure instanceof Error ? failure.message : 'Материал находки не открыт');
    } finally {
      setPending('');
    }
  };

  return (
    <section className={styles.card} aria-label="Ручная проверка находок J4">
      <div className={styles.cardTitle}>
        <FileSearch size={18} />
        <div>
          <h3>Проверка найденных проблем человеком</h3>
          <span>
            {pause.reviewState === 'COMPLETED'
              ? 'Все решения сохранены, точная задача возобновлена'
              : 'По каждой находке требуется отдельное решение другого пользователя'}
          </span>
        </div>
      </div>
      <div className={styles.approvalSummary} role="status">
        <strong>Состояние: {pause.reviewState}</strong>
        <span>Автор исследования: {pause.requestedBy}</span>
        <span>Задача: {pause.taskStatus}</span>
        <span>Пакет находок: <code>{pause.packageHash}</code></span>
      </div>
      {pause.findings.map((finding, index) => {
        const input = inputFor(finding.findingId);
        const busy = pending === `decision:${finding.findingId}`;
        return (
          <article className={styles.findingReview} key={finding.findingId}>
            <header>
              <strong>{index + 1}. {finding.title}</strong>
              <span>{finding.severity}</span>
            </header>
            <dl>
              <div><dt>Наблюдение</dt><dd>{finding.observed}</dd></div>
              <div><dt>Ожидаемое поведение</dt><dd>{finding.expected}</dd></div>
            </dl>
            <div>
              <strong>Очищенные материалы</strong>
              <ul className={styles.materialList}>
                {finding.materials.map((material) => (
                  <li key={material.artifactId}>
                    <span>{material.kind} · {material.byteSize} байт</span>
                    <button
                      type="button"
                      className={styles.secondary}
                      disabled={disabled || Boolean(pending)}
                      onClick={() => loadMaterial(material.artifactId, material.contentHash)}
                    >
                      <FileSearch size={14} /> Открыть материал
                    </button>
                    {materials[material.artifactId]?.mediaType === 'image/png' && (
                      <img
                        className={styles.reviewScreenshot}
                        alt="Очищенный снимок экрана для находки"
                        src={`data:image/png;base64,${materials[material.artifactId].base64Content}`}
                      />
                    )}
                    {materials[material.artifactId]
                      && materials[material.artifactId].mediaType !== 'image/png' && (
                      <pre className={styles.reviewMaterialText}>
                        {materialText(materials[material.artifactId])}
                      </pre>
                    )}
                  </li>
                ))}
              </ul>
            </div>
            {finding.decision ? (
              <div className={styles.approvalSummary} role="status">
                <strong>Решение: {finding.decision.verdict}</strong>
                <span>Проверил: {finding.decision.reviewerSubject}</span>
                <span>Ручное воспроизведение: {finding.decision.reproducedByHuman ? 'да' : 'нет'}</span>
              </div>
            ) : (
              <>
                <label>
                  <span>Пояснение проверяющего</span>
                  <textarea
                    aria-label={`Пояснение по находке ${finding.title}`}
                    value={input.note}
                    onChange={(event) => changeInput(finding.findingId, { note: event.target.value })}
                    disabled={disabled || Boolean(pending) || !reviewReady}
                  />
                </label>
                <label className={styles.checkboxLabel}>
                  <input
                    type="checkbox"
                    checked={input.reproducedByHuman}
                    onChange={(event) => changeInput(finding.findingId, {
                      reproducedByHuman: event.target.checked,
                    })}
                    disabled={disabled || Boolean(pending) || !reviewReady}
                  />
                  Я вручную воспроизвёл эту проблему
                </label>
                <div className={styles.approvalActions}>
                  <button
                    type="button"
                    className={styles.secondary}
                    disabled={disabled || Boolean(pending) || !reviewReady || !input.reproducedByHuman}
                    onClick={() => decide(finding.findingId, 'CONFIRMED')}
                  >
                    <CheckCircle2 size={15} /> {busy ? 'Сохраняем…' : 'Подтвердить проблему'}
                  </button>
                  <button
                    type="button"
                    className={styles.secondary}
                    disabled={disabled || Boolean(pending) || !reviewReady}
                    onClick={() => decide(finding.findingId, 'REJECTED')}
                  >
                    <XCircle size={15} /> Отклонить находку
                  </button>
                  <button
                    type="button"
                    className={styles.secondary}
                    disabled={disabled || Boolean(pending) || !reviewReady}
                    onClick={() => decide(finding.findingId, 'NEEDS_MORE_EVIDENCE')}
                  >
                    <RefreshCw size={15} /> Нужны дополнительные материалы
                  </button>
                </div>
              </>
            )}
          </article>
        );
      })}
      {pause.reviewState === 'PENDING' && (
        <div className={styles.warning} role="status">
          <AlertTriangle size={16} /> {reviewReady
            ? 'До решения по всем находкам итог J4 не считается проверенным.'
            : 'Сервер ещё фиксирует точную паузу. Решения станут доступны после состояния WAITING_APPROVAL.'}
        </div>
      )}
    </section>
  );
};

export default J4FindingReviewPanel;
