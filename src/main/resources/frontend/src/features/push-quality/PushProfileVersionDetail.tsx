import {
  Button,
  MessageBar,
  MessageBarBody,
  MessageBarTitle,
  Spinner,
} from '@fluentui/react-components';
import {
  ArrowLeft20Regular,
  CheckmarkCircle20Regular,
  LockClosed20Regular,
} from '@fluentui/react-icons';
import React, { useEffect, useMemo, useState } from 'react';
import { getPushProfileVersion } from './api';
import type {
  PushProfileCheckType,
  PushProfileForm,
  PushProfilePromptContent,
  PushProfileVersionDetail as PushProfileVersionDetailResource,
} from './pushQualityApiContract.generated';
import {
  PUSH_PROFILE_CHECKS,
  type PushProfileCheckId,
} from './pushProfileBuilderModel';
import styles from './PushProfileBuilderWorkspace.module.css';

const CHECK_TYPES: Record<PushProfileCheckId, PushProfileCheckType> = {
  claims: 'CLAIMS',
  language: 'LANGUAGE',
  tone: 'TONE',
  verification: 'VERIFICATION',
  remediation: 'REMEDIATION',
};

const STRICTNESS_LABELS: Record<
  PushProfileForm['checkStrictness'][PushProfileCheckType],
  string
> = {
  CAREFUL: 'Бережно',
  BALANCED: 'Сбалансированно',
  STRICT: 'Строго',
};

const REACTION_LABELS: Record<PushProfileForm['decision']['reaction'], string> = {
  SHOW: 'Показать замечание',
  REVIEW: 'Отправить на ручную проверку',
  TIGHTEN: 'Ужесточить итоговый результат',
};

const AI_MODE_LABELS: Record<PushProfileForm['decision']['aiMode'], string> = {
  ADVISORY: 'AI даёт подсказки и не меняет итог',
  DECISION: 'AI-замечания учитываются в итоговом решении',
};

const SCOPE_LABELS: Record<string, string> = {
  PROMO: 'Промо',
  WINBACK: 'Возврат пользователя',
  SERVICE: 'Сервисное',
  'ru-RU': 'Русский',
  'kk-KZ': 'Казахский',
  'en-US': 'Английский',
  ANDROID: 'Android',
  IOS: 'iOS',
  WEB: 'Web',
  FCM: 'FCM',
  APNS: 'APNS',
  HUAWEI: 'Huawei Push Kit',
};

const PROMPT_SOURCE_LABELS: Record<
  PushProfilePromptContent['metadata']['source'],
  string
> = {
  BUILT_IN: 'Встроенная инструкция платформы',
  DRAFT_VERSION: 'Настроенная инструкция профиля',
};

const PROMPT_QUALITY_LABELS: Record<
  PushProfilePromptContent['metadata']['qualityState'],
  string
> = {
  NEEDS_CHECK: 'Требует проверки',
  DEVELOPMENT_PASSED: 'Быстрая проверка пройдена',
  CALIBRATED: 'Калибровка пройдена',
};

const scopeValues = (values: string[]): string[] => (
  values.map((value) => SCOPE_LABELS[value] ?? value)
);

const ScopeGroup = ({ label, values }: { label: string; values: string[] }) => (
  <div className={styles.versionDetailScopeGroup}>
    <strong>{label}</strong>
    <div className={styles.versionDetailChips}>
      {scopeValues(values).map((value) => <span key={value}>{value}</span>)}
    </div>
  </div>
);

const Allowance = ({ enabled, label }: { enabled: boolean; label: string }) => (
  <li data-enabled={enabled}>
    <CheckmarkCircle20Regular aria-hidden="true" />
    <span>{label}</span>
    <strong>{enabled ? 'Разрешено' : 'Не разрешено'}</strong>
  </li>
);

const promptCheckName = (prompt: PushProfilePromptContent): string => {
  const check = PUSH_PROFILE_CHECKS.find((candidate) => (
    CHECK_TYPES[candidate.id] === prompt.metadata.checkType
  ));
  return check?.name ?? prompt.metadata.checkType;
};

export const PushProfileVersionDetail: React.FC<{
  projectId: string;
  familyId: string;
  version: number;
  onBack: () => void;
}> = ({ projectId, familyId, version, onBack }) => {
  const [detail, setDetail] = useState<PushProfileVersionDetailResource | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setDetail(null);
    setError(null);
    getPushProfileVersion(projectId, familyId, version)
      .then((resource) => {
        if (!cancelled) setDetail(resource);
      })
      .catch(() => {
        if (!cancelled) {
          setError('Не удалось загрузить сохранённые настройки профиля. Повторите запрос.');
        }
      });
    return () => {
      cancelled = true;
    };
  }, [familyId, projectId, version]);

  const promptsByCheck = useMemo(() => new Map(
    (detail?.prompts ?? []).map((prompt) => [prompt.metadata.checkType, prompt]),
  ), [detail]);

  if (error) {
    return (
      <div className={styles.versionDetailState} role="alert">
        <h2>Настройки версии недоступны</h2>
        <p>{error}</p>
        <div>
          <Button onClick={onBack}>Вернуться к профилям</Button>
          <Button appearance="primary" onClick={() => {
            setError(null);
            setDetail(null);
            getPushProfileVersion(projectId, familyId, version)
              .then(setDetail)
              .catch(() => setError(
                'Не удалось загрузить сохранённые настройки профиля. Повторите запрос.',
              ));
          }}>
            Повторить
          </Button>
        </div>
      </div>
    );
  }

  if (!detail) {
    return (
      <div className={styles.versionDetailState} role="status">
        <Spinner size="medium" />
        <h2>Загружаем настройки версии</h2>
        <p>Получаем сохранённые правила и пять точных инструкций.</p>
      </div>
    );
  }

  const published = detail.version;
  const form = detail.form;
  const versionName = form?.name ?? published.name;
  const versionDescription = form?.description ?? published.description;

  return (
    <article className={styles.versionDetailPage} aria-labelledby="profile-version-title">
      <header className={styles.versionDetailHeader}>
        <Button
          appearance="subtle"
          icon={<ArrowLeft20Regular />}
          aria-label="Вернуться к каталогу профилей"
          onClick={onBack}
        />
        <div>
          <p className={styles.eyebrow}>Сохранённая конфигурация · только чтение</p>
          <div className={styles.versionDetailTitleRow}>
            <h2 id="profile-version-title">{versionName}</h2>
            <span className={styles.defaultBadge}>Версия {published.version}</span>
            {published.defaultProfile && (
              <span className={styles.defaultBadge}>По умолчанию</span>
            )}
            <span className={`${styles.statusBadge} ${
              published.availabilityStatus === 'PUBLISHED'
                ? styles.statusSuccess
                : styles.statusNeutral
            }`}>
              {published.availabilityStatus === 'PUBLISHED'
                ? 'Доступна для аудитов'
                : 'Выведена из использования'}
            </span>
          </div>
          <p>{versionDescription || 'Описание не заполнено.'}</p>
        </div>
        <div className={styles.versionDetailImmutable}>
          <LockClosed20Regular aria-hidden="true" />
          <span>Эта версия неизменяема</span>
        </div>
      </header>

      {!detail.contentAvailable || !form ? (
        <MessageBar intent="warning">
          <MessageBarBody>
            <MessageBarTitle>Полное содержимое старой версии недоступно.</MessageBarTitle>
            Для этой версии сохранены идентификаторы и отпечатки, но форма и тексты
            промптов были опубликованы до появления точной истории конфигурации.
          </MessageBarBody>
        </MessageBar>
      ) : (
        <div className={styles.versionDetailContent}>
          <section className={styles.versionDetailSection} aria-labelledby="version-scope-title">
            <div className={styles.versionDetailSectionHeading}>
              <div>
                <span>01</span>
                <div>
                  <h3 id="version-scope-title">Где применяется профиль</h3>
                  <p>Сохранённая область применения этой версии.</p>
                </div>
              </div>
            </div>
            <div className={styles.versionDetailScopeGrid}>
              <ScopeGroup label="Типы кампаний" values={form.scope.campaignTypes} />
              <ScopeGroup label="Языки" values={form.scope.locales} />
              <ScopeGroup label="Платформы" values={form.scope.platforms} />
              <ScopeGroup label="Провайдеры" values={form.scope.providers} />
            </div>
            <ul className={styles.versionDetailAllowances} aria-label="Допустимые элементы сообщения">
              <Allowance enabled={form.allowances.emojiAllowed} label="Эмодзи" />
              <Allowance enabled={form.allowances.discountsAllowed} label="Скидки" />
              <Allowance enabled={form.allowances.freeDeliveryAllowed} label="Бесплатная доставка" />
              <Allowance enabled={form.allowances.limitedUrgencyAllowed} label="Ограниченная срочность" />
            </ul>
          </section>

          <section className={styles.versionDetailSection} aria-labelledby="version-checks-title">
            <div className={styles.versionDetailSectionHeading}>
              <div>
                <span>02</span>
                <div>
                  <h3 id="version-checks-title">Проверки и их важность</h3>
                  <p>Все пять настроенных проверок участвуют в профиле.</p>
                </div>
              </div>
            </div>
            <div className={styles.versionDetailChecks}>
              {PUSH_PROFILE_CHECKS.map((check, index) => {
                const apiCheck = CHECK_TYPES[check.id];
                return (
                  <article key={check.id}>
                    <span>{String(index + 1).padStart(2, '0')}</span>
                    <div>
                      <h4>{check.name}</h4>
                      <p>{check.description}</p>
                    </div>
                    <dl>
                      <div>
                        <dt>Строгость</dt>
                        <dd>{STRICTNESS_LABELS[form.checkStrictness[apiCheck]]}</dd>
                      </div>
                      <div>
                        <dt>Вес</dt>
                        <dd>{form.decision.weights[apiCheck]}%</dd>
                      </div>
                    </dl>
                  </article>
                );
              })}
            </div>
            <div className={styles.versionDetailDecision}>
              <div><span>Порог строки</span><strong>{form.decision.rowThreshold}</strong></div>
              <div><span>Порог файла</span><strong>{form.decision.batchThreshold}</strong></div>
              <div><span>Реакция</span><strong>{REACTION_LABELS[form.decision.reaction]}</strong></div>
              <div><span>Роль AI</span><strong>{AI_MODE_LABELS[form.decision.aiMode]}</strong></div>
            </div>
          </section>

          <section className={styles.versionDetailSection} aria-labelledby="version-prompts-title">
            <div className={styles.versionDetailSectionHeading}>
              <div>
                <span>03</span>
                <div>
                  <h3 id="version-prompts-title">Сырые промпты</h3>
                  <p>Точные инструкции, зафиксированные при публикации версии.</p>
                </div>
              </div>
              <strong>{detail.prompts.length} из 5 доступны</strong>
            </div>
            <div className={styles.versionDetailPrompts}>
              {PUSH_PROFILE_CHECKS.map((check, index) => {
                const prompt = promptsByCheck.get(CHECK_TYPES[check.id]);
                if (!prompt) return null;
                return (
                  <details key={check.id} open={index === 0 ? true : undefined}>
                    <summary>
                      <span>{String(index + 1).padStart(2, '0')}</span>
                      <div>
                        <strong>{promptCheckName(prompt)}</strong>
                        <small>
                          {PROMPT_SOURCE_LABELS[prompt.metadata.source]}
                          {' · '}{PROMPT_QUALITY_LABELS[prompt.metadata.qualityState]}
                        </small>
                      </div>
                    </summary>
                    <div className={styles.versionDetailPromptBody}>
                      <pre>{prompt.promptText}</pre>
                      <dl>
                        <div><dt>Версия инструкции</dt><dd>{prompt.metadata.promptVersion
                          ?? prompt.metadata.builtInVersion ?? '—'}</dd></div>
                        <div><dt>Safety envelope</dt><dd>{prompt.metadata.protection.safetyEnvelopeVersion}</dd></div>
                        <div><dt>Схема ответа</dt><dd>{prompt.metadata.protection.outputSchemaVersion}</dd></div>
                        <div><dt>Привязка модели</dt><dd>{prompt.metadata.protection.modelBindingVersion}</dd></div>
                        <div className={styles.versionDetailDigest}>
                          <dt>Отпечаток промпта</dt>
                          <dd><code>{prompt.metadata.promptDigest}</code></dd>
                        </div>
                      </dl>
                    </div>
                  </details>
                );
              })}
            </div>
          </section>

          <section className={styles.versionDetailMetadata} aria-label="Технические сведения версии">
            <div><span>Опубликовал</span><strong>{published.publishedBy}</strong></div>
            <div><span>Дата публикации</span><strong>{new Date(published.publishedAt).toLocaleString('ru-RU')}</strong></div>
            <div><span>Схема профиля</span><strong>{published.profileSchemaVersion}</strong></div>
            <div className={styles.versionDetailDigest}>
              <span>Отпечаток конфигурации</span>
              <code>{published.configFingerprint}</code>
            </div>
          </section>
        </div>
      )}
    </article>
  );
};

export default PushProfileVersionDetail;
