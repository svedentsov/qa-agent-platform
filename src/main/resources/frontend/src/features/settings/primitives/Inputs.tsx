import React, { InputHTMLAttributes, SelectHTMLAttributes } from 'react';
import styles from './Primitives.module.css';

/**
 * Примитив текстового поля ввода.
 */
export const SettingInput = (props: InputHTMLAttributes<HTMLInputElement>) => (
    <input className={styles.input} {...props} />
);

/**
 * Примитив выпадающего списка.
 */
export const SettingSelect = (props: SelectHTMLAttributes<HTMLSelectElement>) => (
    <select className={styles.select} {...props}>
        {props.children}
    </select>
);
