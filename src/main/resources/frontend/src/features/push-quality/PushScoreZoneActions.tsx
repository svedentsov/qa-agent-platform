import { PushSelect, PushStatusBadge } from './PushQualityPlatformUi';
import type { PushScoreDecisionPolicy, PushScoreZoneRule } from './pushQualityApiContract.generated';
import {
  PUSH_SCORE_QUALITY_ZONES,
  PUSH_SCORE_QUALITY_ZONE_LABELS,
  PUSH_SCORE_ZONE_ACTION_LABELS,
  PUSH_SCORE_ZONE_SCOPES,
  PUSH_SCORE_ZONE_SCOPE_LABELS,
  setPushScoreZoneAction,
} from './pushProfileDecisionPolicy';
import styles from './PushScoreSettingsTable.module.css';

const actionTones = { NONE: 'neutral', WARN: 'warning', REVIEW: 'informative', BLOCK: 'danger' } as const;

/** The same policy is editable in a draft and read-only in its published snapshot. */
export const PushScoreZoneActions = ({ policy, onChange }: {
  policy: PushScoreDecisionPolicy;
  onChange?: (change: (current: PushScoreDecisionPolicy) => PushScoreDecisionPolicy) => void;
}) => (
  <section className={styles.section} aria-label="Действия по цветовым зонам">
    <div className={styles.heading}>
      <h5>Действия по цветовым зонам</h5>
      <p>
        Общие правила для всех групп и проверок. Используются диапазоны итоговой оценки
        и значения столбца «Пороги». При нескольких причинах действует самое строгое решение.
      </p>
    </div>
    <div className={styles.viewport}>
      <table className={styles.table} aria-label="Общие действия по зонам">
        <thead>
          <tr>
            <th scope="col">Область</th>
            {PUSH_SCORE_QUALITY_ZONES.map(zone => (
              <th scope="col" key={zone}>
                {PUSH_SCORE_QUALITY_ZONE_LABELS[zone]}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {PUSH_SCORE_ZONE_SCOPES.map(scope => (
            <tr key={scope}>
              <th scope="row">{PUSH_SCORE_ZONE_SCOPE_LABELS[scope]}</th>
              {PUSH_SCORE_QUALITY_ZONES.map(zone => {
                const action = policy.zoneRules?.find(rule => rule.scope === scope && rule.zone === zone)?.action ?? 'NONE';
                return (
                  <td key={zone}>
                    {onChange ? (
                      <PushSelect
                        aria-label={`${PUSH_SCORE_ZONE_SCOPE_LABELS[scope]} — ${PUSH_SCORE_QUALITY_ZONE_LABELS[zone].toLowerCase()}`}
                        value={action}
                        onChange={event => {
                          const nextAction = event.target.value as PushScoreZoneRule['action'] | 'NONE';
                          onChange(current => setPushScoreZoneAction(current, scope, zone, nextAction));
                        }}
                      >
                        {Object.entries(PUSH_SCORE_ZONE_ACTION_LABELS).map(([value, label]) => (
                          <option key={value} value={value}>{label}</option>
                        ))}
                      </PushSelect>
                    ) : (
                      <PushStatusBadge tone={actionTones[action]}>{PUSH_SCORE_ZONE_ACTION_LABELS[action]}</PushStatusBadge>
                    )}
                  </td>
                );
              })}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    <p className={styles.note}>
      «Без действия» не добавляет нового ограничения и сохраняет решение остальных правил.
      Выключенные и не учитываемые проверки и группы исключены из этих правил.
      Проверка «Не учитывается» может блокировать пуш только через включённую «Блокирующую».
      Отсутствующий результат не считается красной зоной.
    </p>
  </section>
);
