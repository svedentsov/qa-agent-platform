import { Button } from '@fluentui/react-components';
import React from 'react';
import {
  FilterInput,
  FilterSelect,
} from '../../components/table-toolbar';
import type { PushRowFilters } from './types';
import styles from './PushQualityPage.module.css';

type Props = {
  draftFilters: PushRowFilters;
  filterActive: boolean;
  onApply: () => void;
  onReset: () => void;
  onUpdate: (name: keyof PushRowFilters, value: string) => void;
};

export const PushFindingsFilters: React.FC<Props> = ({
  draftFilters,
  filterActive,
  onApply,
  onReset,
  onUpdate,
}) => (
  <form
    className={styles.findingsFilters}
    onSubmit={(event) => {
      event.preventDefault();
      onApply();
    }}
  >
    <label>
      <span>Системный вердикт</span>
      <FilterSelect
        aria-label="Системный вердикт"
        value={draftFilters.systemVerdict ?? ''}
        onChange={(event) => onUpdate(
          'systemVerdict',
          event.target.value,
        )}
      >
        <option value="">Все</option>
        <option value="PASS">Пройдено</option>
        <option value="WARN">Предупреждение</option>
        <option value="REVIEW">Требует проверки</option>
        <option value="BLOCK">Заблокировано</option>
      </FilterSelect>
    </label>
    <label>
      <span>Итоговый вердикт</span>
      <FilterSelect
        aria-label="Итоговый вердикт"
        value={draftFilters.effectiveVerdict ?? ''}
        onChange={(event) => onUpdate(
          'effectiveVerdict',
          event.target.value,
        )}
      >
        <option value="">Все</option>
        <option value="PASS">Пройдено</option>
        <option value="WARN">Предупреждение</option>
        <option value="REVIEW">Требует проверки</option>
        <option value="BLOCK">Заблокировано</option>
      </FilterSelect>
    </label>
    <label>
      <span>Критичность</span>
      <FilterSelect
        aria-label="Критичность"
        value={draftFilters.severity ?? ''}
        onChange={(event) => onUpdate('severity', event.target.value)}
      >
        <option value="">Все</option>
        <option value="CRITICAL">Критическая</option>
        <option value="HIGH">Высокая</option>
        <option value="MEDIUM">Средняя</option>
        <option value="LOW">Низкая</option>
        <option value="INFO">Информационная</option>
      </FilterSelect>
    </label>
    <label>
      <span>Код правила</span>
      <FilterInput
        aria-label="Код правила"
        type="text"
        inputMode="text"
        placeholder="Например, REQUIRES_FACT_CHECK"
        value={draftFilters.ruleCode ?? ''}
        onChange={(event) => onUpdate('ruleCode', event.target.value)}
      />
    </label>
    <label>
      <span>Тип утверждения</span>
      <FilterInput
        aria-label="Тип утверждения"
        type="text"
        inputMode="text"
        placeholder="Например, DISCOUNT"
        value={draftFilters.claimType ?? ''}
        onChange={(event) => onUpdate('claimType', event.target.value)}
      />
    </label>
    <label>
      <span>Язык</span>
      <FilterInput
        aria-label="Язык"
        type="text"
        inputMode="text"
        placeholder="Код BCP 47, например ru"
        value={draftFilters.language ?? ''}
        onChange={(event) => onUpdate('language', event.target.value)}
      />
    </label>
    <label>
      <span>Состояние проверки</span>
      <FilterSelect
        aria-label="Состояние проверки"
        value={draftFilters.reviewState ?? ''}
        onChange={(event) => onUpdate('reviewState', event.target.value)}
      >
        <option value="">Все</option>
        <option value="PENDING">Ожидает проверки</option>
        <option value="UNREVIEWED">Не проверено</option>
        <option value="APPROVED">Подтверждено</option>
        <option value="REJECTED">Отклонено</option>
        <option value="OVERRIDDEN">Переопределено</option>
      </FilterSelect>
    </label>
    <label>
      <span>Строка-выброс</span>
      <FilterSelect
        aria-label="Строка-выброс"
        value={draftFilters.outlier ?? ''}
        onChange={(event) => onUpdate('outlier', event.target.value)}
      >
        <option value="">Все</option>
        <option value="true">Только выбросы</option>
        <option value="false">Без выбросов</option>
      </FilterSelect>
    </label>
    <label>
      <span>Точный дубликат</span>
      <FilterSelect
        aria-label="Точный дубликат"
        value={draftFilters.duplicate ?? ''}
        onChange={(event) => onUpdate('duplicate', event.target.value)}
      >
        <option value="">Все</option>
        <option value="true">Только точные дубликаты</option>
        <option value="false">Без точных дубликатов</option>
      </FilterSelect>
    </label>
    <label>
      <span>Состояние семантической оценки</span>
      <FilterSelect
        aria-label="Состояние семантической оценки"
        value={draftFilters.semanticState ?? ''}
        onChange={(event) => onUpdate(
          'semanticState',
          event.target.value,
        )}
      >
        <option value="">Все</option>
        <option value="NOT_REQUESTED">Не запрошено</option>
        <option value="QUEUED">В очереди</option>
        <option value="RUNNING">Выполняется</option>
        <option value="COMPLETED">Завершено</option>
        <option value="PARTIAL">Частично</option>
        <option value="ABSTAINED">Модель воздержалась</option>
        <option value="FAILED">Ошибка</option>
        <option value="UNCALIBRATED">Не откалибровано</option>
      </FilterSelect>
    </label>
    <label>
      <span>Идентификатор кластера</span>
      <FilterInput
        aria-label="Идентификатор кластера"
        type="text"
        inputMode="text"
        placeholder="UUID семантического кластера"
        value={draftFilters.clusterId ?? ''}
        onChange={(event) => onUpdate('clusterId', event.target.value)}
      />
    </label>
    <label>
      <span>Оценка от</span>
      <FilterInput
        aria-label="Оценка от"
        type="number"
        min="0"
        max="100"
        step="0.1"
        value={draftFilters.minimumScore ?? ''}
        onChange={(event) => onUpdate('minimumScore', event.target.value)}
      />
    </label>
    <label>
      <span>Оценка до</span>
      <FilterInput
        aria-label="Оценка до"
        type="number"
        min="0"
        max="100"
        step="0.1"
        value={draftFilters.maximumScore ?? ''}
        onChange={(event) => onUpdate('maximumScore', event.target.value)}
      />
    </label>
    <label>
      <span>Платформа</span>
      <FilterInput
        aria-label="Платформа"
        type="text"
        inputMode="text"
        placeholder="Например, ANDROID"
        value={draftFilters.platform ?? ''}
        onChange={(event) => onUpdate('platform', event.target.value)}
      />
    </label>
    <label>
      <span>Провайдер</span>
      <FilterInput
        aria-label="Провайдер"
        type="text"
        inputMode="text"
        placeholder="Например, FCM"
        value={draftFilters.provider ?? ''}
        onChange={(event) => onUpdate('provider', event.target.value)}
      />
    </label>
    <div className={styles.filterActions}>
      <Button appearance="primary" type="submit">
        Применить фильтры
      </Button>
      <Button
        appearance="subtle"
        type="button"
        disabled={!filterActive && !Object.values(draftFilters).some(Boolean)}
        onClick={onReset}
      >
        Сбросить
      </Button>
    </div>
  </form>
);
