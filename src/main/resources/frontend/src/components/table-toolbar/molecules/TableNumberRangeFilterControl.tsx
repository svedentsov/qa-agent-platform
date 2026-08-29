import React, { useEffect, useMemo, useState } from "react";
import { Button } from "../../elements/Button";
import { FilterInput } from "../atoms";
import { TableFilterControl } from "./TableFilterControl";
import styles from "./TableNumberRangeFilterControl.module.css";

export interface TableNumberRangeFilterControlProps {
  label: string;
  minimum: number;
  maximum: number;
  minimumValue: string;
  maximumValue: string;
  badgeCount?: number;
  onApply: (minimumValue: string, maximumValue: string) => void;
  onClear: () => void;
  step?: number;
  ariaLabel?: string;
  popoverLabel?: string;
  title?: string;
  description?: string;
  minimumLabel?: string;
  maximumLabel?: string;
  minimumInputAriaLabel?: string;
  maximumInputAriaLabel?: string;
  minimumSliderAriaLabel?: string;
  maximumSliderAriaLabel?: string;
  sliderAriaLabel?: string;
  valueUnit?: string;
  allValuesLabel?: string;
}

const boundedNumber = (
  value: string,
  fallback: number,
  minimum: number,
  maximum: number,
): number => {
  if (value.trim() === "") return fallback;
  const parsed = Number(value);
  if (!Number.isFinite(parsed)) return fallback;
  return Math.min(maximum, Math.max(minimum, parsed));
};

const nonDefaultBoundary = (value: string, defaultValue: number): string => {
  const trimmed = value.trim();
  if (trimmed === "" || Number(trimmed) === defaultValue) return "";
  return trimmed;
};

const rangeValidationError = (
  minimumValue: string,
  maximumValue: string,
  minimum: number,
  maximum: number,
): string | null => {
  const parsedMinimum =
    minimumValue.trim() === "" ? null : Number(minimumValue);
  const parsedMaximum =
    maximumValue.trim() === "" ? null : Number(maximumValue);
  if (
    (parsedMinimum != null &&
      (!Number.isFinite(parsedMinimum) ||
        parsedMinimum < minimum ||
        parsedMinimum > maximum)) ||
    (parsedMaximum != null &&
      (!Number.isFinite(parsedMaximum) ||
        parsedMaximum < minimum ||
        parsedMaximum > maximum))
  ) {
    return `Укажите значения от ${minimum} до ${maximum}`;
  }
  if (
    parsedMinimum != null &&
    parsedMaximum != null &&
    parsedMinimum > parsedMaximum
  ) {
    return "Значение «От» не может быть больше значения «До»";
  }
  return null;
};

export const TableNumberRangeFilterControl: React.FC<
  TableNumberRangeFilterControlProps
> = ({
  label,
  minimum,
  maximum,
  minimumValue,
  maximumValue,
  badgeCount,
  onApply,
  onClear,
  step = 1,
  ariaLabel = `Фильтр по ${label.toLocaleLowerCase("ru-RU")}`,
  popoverLabel = `Интервал: ${label.toLocaleLowerCase("ru-RU")}`,
  title = `Интервал: ${label.toLocaleLowerCase("ru-RU")}`,
  description = "Границы включаются в результат",
  minimumLabel = "От",
  maximumLabel = "До",
  minimumInputAriaLabel = `${label} от`,
  maximumInputAriaLabel = `${label} до`,
  minimumSliderAriaLabel = `Нижняя граница: ${label}`,
  maximumSliderAriaLabel = `Верхняя граница: ${label}`,
  sliderAriaLabel = `Ползунок интервала: ${label.toLocaleLowerCase("ru-RU")}`,
  valueUnit = "",
  allValuesLabel,
}) => {
  const [draftMinimum, setDraftMinimum] = useState(minimumValue);
  const [draftMaximum, setDraftMaximum] = useState(maximumValue);

  useEffect(() => {
    setDraftMinimum(minimumValue);
    setDraftMaximum(maximumValue);
  }, [maximumValue, minimumValue]);

  const appliedMinimum = nonDefaultBoundary(minimumValue, minimum);
  const appliedMaximum = nonDefaultBoundary(maximumValue, maximum);
  const active = Boolean(appliedMinimum || appliedMaximum);
  const validationError = useMemo(
    () => rangeValidationError(draftMinimum, draftMaximum, minimum, maximum),
    [draftMaximum, draftMinimum, maximum, minimum],
  );
  const sliderMinimum = boundedNumber(draftMinimum, minimum, minimum, maximum);
  const sliderMaximum = boundedNumber(draftMaximum, maximum, minimum, maximum);
  const trackMinimum = Math.min(sliderMinimum, sliderMaximum);
  const trackMaximum = Math.max(sliderMinimum, sliderMaximum);
  const rangeSpan = Math.max(maximum - minimum, Number.EPSILON);
  const trackStart = ((trackMinimum - minimum) / rangeSpan) * 100;
  const trackWidth = ((trackMaximum - trackMinimum) / rangeSpan) * 100;
  const valueLabel = `${appliedMinimum || minimum}–${
    appliedMaximum || maximum
  }`;
  const valueText = (value: number) =>
    `${value}${valueUnit ? ` ${valueUnit}` : ""}`;

  const clear = () => {
    setDraftMinimum("");
    setDraftMaximum("");
    onClear();
  };
  const apply = (): boolean => {
    if (validationError) return false;
    onApply(
      nonDefaultBoundary(draftMinimum, minimum),
      nonDefaultBoundary(draftMaximum, maximum),
    );
    return true;
  };
  const updateMinimumFromSlider = (value: number) => {
    const nextValue = Math.min(Math.max(value, minimum), sliderMaximum);
    setDraftMinimum(nextValue === minimum ? "" : String(nextValue));
  };
  const updateMaximumFromSlider = (value: number) => {
    const nextValue = Math.max(Math.min(value, maximum), sliderMinimum);
    setDraftMaximum(nextValue === maximum ? "" : String(nextValue));
  };

  return (
    <TableFilterControl
      label={label}
      valueLabel={valueLabel}
      emptyValueLabel={allValuesLabel ?? label}
      active={active}
      badgeCount={badgeCount}
      onClear={clear}
      clearVariant="badge"
      ariaLabel={ariaLabel}
      popoverLabel={popoverLabel}
    >
      {(close) => (
        <form
          className={styles.panel}
          aria-label={popoverLabel}
          onSubmit={(event) => {
            event.preventDefault();
            if (apply()) close();
          }}
        >
          <div className={styles.header}>
            <div className={styles.headerRow}>
              <strong>{title}</strong>
              <button
                type="button"
                className={styles.allValuesButton}
                aria-pressed={!active}
                onClick={() => {
                  clear();
                  close();
                }}
              >
                {allValuesLabel ?? `Все ${label.toLocaleLowerCase('ru-RU')}`}
              </button>
            </div>
            <span>{description}</span>
          </div>
          <div className={styles.combinedControl}>
            <div
              className={styles.slider}
              data-table-number-range-slider="true"
              role="group"
              aria-label={sliderAriaLabel}
            >
              <svg
                className={styles.sliderTrack}
                viewBox="0 0 100 4"
                preserveAspectRatio="none"
                focusable="false"
                aria-hidden="true"
              >
                <rect
                  className={styles.sliderTrackBase}
                  x="0"
                  y="0"
                  width="100"
                  height="4"
                  rx="2"
                />
                <rect
                  className={styles.sliderTrackActive}
                  data-table-number-range-active-track="true"
                  x={trackStart}
                  y="0"
                  width={trackWidth}
                  height="4"
                  rx="2"
                />
              </svg>
              <input
                className={`${styles.sliderInput} ${
                  sliderMinimum >= sliderMaximum - step * 5
                    ? styles.sliderInputFront
                    : ""
                }`}
                aria-label={minimumSliderAriaLabel}
                aria-valuetext={valueText(sliderMinimum)}
                type="range"
                min={minimum}
                max={maximum}
                step={step}
                value={sliderMinimum}
                onChange={(event) =>
                  updateMinimumFromSlider(event.currentTarget.valueAsNumber)
                }
              />
              <input
                className={styles.sliderInput}
                aria-label={maximumSliderAriaLabel}
                aria-valuetext={valueText(sliderMaximum)}
                type="range"
                min={minimum}
                max={maximum}
                step={step}
                value={sliderMaximum}
                onChange={(event) =>
                  updateMaximumFromSlider(event.currentTarget.valueAsNumber)
                }
              />
            </div>
            <div className={styles.fields}>
              <label>
                <span>{minimumLabel}</span>
                <FilterInput
                  aria-label={minimumInputAriaLabel}
                  type="number"
                  inputMode="decimal"
                  min={minimum}
                  max={maximum}
                  step={String(step)}
                  placeholder={String(minimum)}
                  value={draftMinimum}
                  onChange={(event) =>
                    setDraftMinimum(event.currentTarget.value)
                  }
                />
              </label>
              <span className={styles.separator} aria-hidden="true">
                —
              </span>
              <label>
                <span>{maximumLabel}</span>
                <FilterInput
                  aria-label={maximumInputAriaLabel}
                  type="number"
                  inputMode="decimal"
                  min={minimum}
                  max={maximum}
                  step={String(step)}
                  placeholder={String(maximum)}
                  value={draftMaximum}
                  onChange={(event) =>
                    setDraftMaximum(event.currentTarget.value)
                  }
                />
              </label>
            </div>
          </div>
          {validationError && (
            <p className={styles.error} role="alert">
              {validationError}
            </p>
          )}
          <div className={styles.actions}>
            <Button
              appearance="subtle"
              type="button"
              disabled={!active && !draftMinimum && !draftMaximum}
              onClick={clear}
            >
              Сбросить
            </Button>
            <Button
              appearance="primary"
              type="submit"
              disabled={Boolean(validationError)}
            >
              Применить
            </Button>
          </div>
        </form>
      )}
    </TableFilterControl>
  );
};
