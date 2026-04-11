import React from 'react';
import styles from './FormFields.module.css';

interface FormFieldProps {
    label: string;
    children: React.ReactNode;
    required?: boolean;
}

export const FormField: React.FC<FormFieldProps> = ({ label, children, required }) => {
    return (
        <div className={styles.field}>
            <label className={styles.label}>
                {label}
                {required && <span style={{ color: 'hsl(var(--destructive))' }}> *</span>}
            </label>
            {children}
        </div>
    );
};

interface FormFieldsGridProps {
    children: React.ReactNode;
}

export const FormFieldsGrid: React.FC<FormFieldsGridProps> = ({ children }) => {
    return <div className={styles.fieldsGrid}>{children}</div>;
};