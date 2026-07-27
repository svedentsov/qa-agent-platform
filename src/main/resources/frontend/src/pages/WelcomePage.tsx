import React from 'react';
import styles from './WelcomePage.module.css';

interface WelcomePageProps {
    onCreateChat?: () => void;
}

export function WelcomePage({ onCreateChat }: WelcomePageProps = {}) {
    return (
        <div className={styles.welcomeContainer}>
            <h2>Добро пожаловать в платформу ИИ-агентов!</h2>
            <p>Выберите чат или нажмите "+ Новый чат" в панели слева, чтобы начать работу.</p>
            {onCreateChat && (
                <button
                    type="button"
                    className={styles.createChatButton}
                    onClick={onCreateChat}
                >
                    + Новый чат
                </button>
            )}
        </div>
    );
}
