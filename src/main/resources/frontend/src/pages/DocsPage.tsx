import React from 'react';
import styles from './DocsPage.module.css';

/**
 * Компонент-страница для отображения документации Swagger UI внутри SPA.
 * Использует `<iframe>` для встраивания внешнего HTML-контента, сохраняя
 * при этом основной макет приложения (боковую панель, заголовок).
 *
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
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
