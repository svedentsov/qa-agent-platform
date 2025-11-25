import React, { FC, useState, useRef } from 'react';
import { ChevronsUpDown, Plus, FolderGit2, Box, Layers } from 'lucide-react';
import { Popover } from './Popover';
import styles from './SidebarHeader.module.css';

/**
 * @interface Project
 * @description Структура данных для проекта.
 */
interface Project {
    name: string;
    logo: React.ElementType;
    plan: string;
}

// Mock-данные проектов
const PROJECTS: Project[] = [
    { name: 'RAG Service', logo: FolderGit2, plan: 'Production' },
    { name: 'Analytics Platform', logo: Box, plan: 'Staging' },
    { name: 'Legacy Monolith', logo: Layers, plan: 'Development' },
];

/**
 * Компонент заголовка боковой панели.
 * Реализует переключатель проектов (Workspace Switcher).
 */
export const SidebarHeader: FC = () => {
    const [activeProject, setActiveProject] = useState<Project>(PROJECTS[0]);
    const [isOpen, setIsOpen] = useState(false);
    const triggerRef = useRef<HTMLButtonElement>(null);

    const handleProjectSelect = (project: Project) => {
        setActiveProject(project);
        setIsOpen(false);
    };

    const trigger = (
        <button
            ref={triggerRef}
            className={styles.switcherButton}
            onClick={() => setIsOpen(!isOpen)}
            aria-label="Переключить проект"
            aria-expanded={isOpen}
        >
            <div className={styles.logoBox}>
                <activeProject.logo className={styles.logoIcon} />
            </div>
            <div className={styles.infoBox}>
                <span className={styles.projectName}>{activeProject.name}</span>
                <span className={styles.projectPlan}>{activeProject.plan}</span>
            </div>
            <ChevronsUpDown size={16} className={styles.chevronIcon} />
        </button>
    );

    const menuContent = (
        <div className={styles.menuContainer}>
            <div className={styles.menuLabel}>Проекты</div>
            {PROJECTS.map((project, index) => (
                <button
                    key={project.name}
                    className={`${styles.menuItem} ${activeProject.name === project.name ? styles.active : ''}`}
                    onClick={() => handleProjectSelect(project)}
                >
                    <div className={styles.logoBox}>
                        <project.logo className={styles.logoIcon} />
                    </div>
                    <span>{project.name}</span>
                    <span className={styles.shortcut}>⌘{index + 1}</span>
                </button>
            ))}
            <div className={styles.separator} />
            <button className={`${styles.menuItem} ${styles.menuAction}`} onClick={() => console.log('Create Project')}>
                <div className={styles.logoBox} style={{ background: 'transparent', border: '1px solid hsl(var(--border))', color: 'hsl(var(--foreground))' }}>
                    <Plus size={14} />
                </div>
                <span>Создать проект</span>
            </button>
        </div>
    );

    return (
        <div className={styles.headerContainer}>
            <Popover
                trigger={trigger}
                isOpen={isOpen}
                onClose={() => setIsOpen(false)}
                triggerRef={triggerRef}
                position="right-end"
            >
                {menuContent}
            </Popover>
        </div>
    );
};
