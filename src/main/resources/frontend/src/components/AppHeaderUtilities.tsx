import { memo, type FC } from 'react';
import { SystemMetricsWidget } from './SystemMetricsWidget';
import { UserMenu } from './UserMenu';
import styles from './AppHeaderUtilities.module.css';

const AppHeaderUtilitiesComponent: FC = () => (
    <div
        className={styles.root}
        role="group"
        aria-label="Системные и пользовательские действия"
        data-app-header-utilities="true"
    >
        <SystemMetricsWidget headerAction />
        <UserMenu />
    </div>
);

export const AppHeaderUtilities = memo(AppHeaderUtilitiesComponent);
