import React, { useId } from 'react';
import styles from './FormFields.module.css';

interface FieldControlProps {
    id?: string;
    required?: boolean;
    disabled?: boolean;
    'aria-describedby'?: string;
    'aria-errormessage'?: string;
    'aria-invalid'?: React.AriaAttributes['aria-invalid'];
}

export interface FieldProps {
    label: React.ReactNode;
    children: React.ReactNode;
    required?: boolean;
    disabled?: boolean;
    hint?: React.ReactNode;
    error?: React.ReactNode;
    controlId?: string;
    className?: string;
}

const mergeIds = (...values: Array<string | undefined>): string | undefined => {
    const ids = values
        .flatMap((value) => value?.split(/\s+/) ?? [])
        .filter(Boolean);

    return ids.length > 0 ? Array.from(new Set(ids)).join(' ') : undefined;
};

/**
 * Canonical platform field contract. It owns the accessible relationship between
 * one form control and its label, hint and validation message.
 */
export const Field: React.FC<FieldProps> = ({
    label,
    children,
    required,
    disabled,
    hint,
    error,
    controlId,
    className = '',
}) => {
    const generatedId = `field-${useId().replace(/:/g, '')}`;
    const child = React.Children.count(children) === 1 && React.isValidElement<FieldControlProps>(children)
        ? children
        : null;
    const resolvedControlId = controlId ?? child?.props.id ?? generatedId;
    const resolvedRequired = required ?? child?.props.required ?? false;
    const resolvedDisabled = disabled ?? child?.props.disabled ?? false;
    const hasHint = hint !== undefined && hint !== null && hint !== false && hint !== '';
    const hasError = error !== undefined && error !== null && error !== false && error !== '';
    const hintId = hasHint ? `${resolvedControlId}-hint` : undefined;
    const errorId = hasError ? `${resolvedControlId}-error` : undefined;
    const describedBy = mergeIds(child?.props['aria-describedby'], hintId, errorId);
    const control = child
        ? React.cloneElement(child, {
            id: resolvedControlId,
            required: resolvedRequired || undefined,
            disabled: resolvedDisabled || undefined,
            'aria-describedby': describedBy,
            'aria-errormessage': child.props['aria-errormessage'] ?? errorId,
            'aria-invalid': hasError ? true : child.props['aria-invalid'],
        })
        : children;
    const fieldClassName = [styles.field, className].filter(Boolean).join(' ');

    return (
        <div
            className={fieldClassName}
            data-disabled={resolvedDisabled ? 'true' : undefined}
            data-invalid={hasError ? 'true' : undefined}
        >
            <label
                className={styles.label}
                htmlFor={resolvedControlId}
                onPointerDown={(event) => event.preventDefault()}
                onClick={(event) => event.preventDefault()}
            >
                <span className={styles.labelText}>{label}</span>
                {resolvedRequired && (
                    <span className={styles.requiredIndicator} aria-hidden="true">*</span>
                )}
            </label>
            {control}
            {hasHint && (
                <div className={styles.hint} id={hintId}>
                    {hint}
                </div>
            )}
            {hasError && (
                <div className={styles.error} id={errorId} role="alert">
                    {error}
                </div>
            )}
        </div>
    );
};

/** @deprecated Prefer the canonical Field name. */
export const FormField = Field;

export interface FieldsetProps {
    legend: React.ReactNode;
    children: React.ReactNode;
    required?: boolean;
    disabled?: boolean;
    hint?: React.ReactNode;
    error?: React.ReactNode;
    className?: string;
}

/**
 * Canonical platform contract for a related group of controls. It mirrors
 * Field's hint and error semantics without pretending that one checkbox owns
 * the group's validation state.
 */
export const Fieldset: React.FC<FieldsetProps> = ({
    legend,
    children,
    required,
    disabled,
    hint,
    error,
    className = '',
}) => {
    const generatedId = `fieldset-${useId().replace(/:/g, '')}`;
    const hasHint = hint !== undefined && hint !== null && hint !== false && hint !== '';
    const hasError = error !== undefined && error !== null && error !== false && error !== '';
    const requiredId = required ? `${generatedId}-required` : undefined;
    const hintId = hasHint ? `${generatedId}-hint` : undefined;
    const errorId = hasError ? `${generatedId}-error` : undefined;
    const fieldsetClassName = [styles.fieldset, className].filter(Boolean).join(' ');

    return (
        <fieldset
            className={fieldsetClassName}
            disabled={disabled}
            aria-describedby={mergeIds(requiredId, hintId, errorId)}
            aria-errormessage={errorId}
            aria-invalid={hasError || undefined}
            data-disabled={disabled ? 'true' : undefined}
            data-invalid={hasError ? 'true' : undefined}
        >
            <legend className={styles.fieldsetLegend}>
                <span className={styles.labelText}>{legend}</span>
                {required && (
                    <span className={styles.requiredIndicator} aria-hidden="true">*</span>
                )}
            </legend>
            {required && (
                <span className={styles.visuallyHidden} id={requiredId}>
                    Обязательный выбор.
                </span>
            )}
            {children}
            {hasHint && (
                <div className={styles.hint} id={hintId}>
                    {hint}
                </div>
            )}
            {hasError && (
                <div className={styles.error} id={errorId} role="alert">
                    {error}
                </div>
            )}
        </fieldset>
    );
};

export interface FormFieldsGridProps {
    children: React.ReactNode;
    className?: string;
}

export const FormFieldsGrid: React.FC<FormFieldsGridProps> = ({ children, className = '' }) => {
    const classNames = [styles.fieldsGrid, className].filter(Boolean).join(' ');
    return <div className={classNames}>{children}</div>;
};
