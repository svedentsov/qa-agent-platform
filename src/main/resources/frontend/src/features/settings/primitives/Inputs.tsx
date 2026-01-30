import React, { InputHTMLAttributes, SelectHTMLAttributes } from 'react';
import styles from './Primitives.module.css';

export const SettingInput = (props: InputHTMLAttributes<HTMLInputElement>) => (
    <input className={styles.input} {...props} />
);

export const SettingSelect = (props: SelectHTMLAttributes<HTMLSelectElement>) => (
    <select className={styles.select} {...props}>
        {props.children}
    </select>
);
