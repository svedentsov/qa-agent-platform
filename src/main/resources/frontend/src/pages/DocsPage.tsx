import React from 'react';
import styles from './DocsPage.module.css';

export function DocsPage() {
    return (
        <div className={styles.docsContainer}>
            <iframe
                src="/swagger-ui.html"
                title="API Documentation"
                className={styles.iframe}
            />
        </div>
    );
}
