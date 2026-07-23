import { useCallback, useEffect, useState } from 'react';
import type { FC } from 'react';
import {
  Activity,
  Bot,
  Cpu,
  Database,
  ScrollText,
  Settings as SettingsIcon,
  ShieldCheck,
  Wrench,
} from 'lucide-react';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useAuthStore } from '../../state/useUserStore';
import { useRouter } from '../../hooks/useRouter';
import { AccessDenied } from '../iam/components/AccessDenied';
import { ProfileSettingsPage } from '../iam/profile/ProfileSettingsPage';
import { UsersPage } from '../iam/users/UsersPage';
import { UserDetailsPage } from '../iam/users/UserDetailsPage';
import { RolesPage } from '../iam/access/RolesPage';
import {
  canUseAdminControlPlane,
  PERMISSIONS,
} from '../iam/permissions/permissionSelectors';
import { SettingsShell, type NavItemDef } from './layouts/SettingsShell';
import { SettingsActions } from './SettingsActions';
import { LlmConnectionPanel } from './features/LlmConnectionPanel';
import { DatabasePanel } from './features/DatabasePanel';
import { LoggingPanel } from './features/LoggingPanel';
import { AgentConfigPanel } from './features/AgentConfigPanel';
import { SecurityPanel } from './features/SecurityPanel';
import { GeneralSettingsPanel } from './features/GeneralSettingsPanel';
import { MaintenancePanel } from './features/MaintenancePanel';

const SYSTEM_ITEMS: NavItemDef[] = [
  { id: 'system/llm', label: 'Языковая модель', icon: Cpu, description: 'Подключение и назначение моделей' },
  { id: 'system/agents', label: 'Агенты', icon: Bot, description: 'Конфигурация AI-агентов' },
  { id: 'system/db', label: 'База данных', icon: Database, description: 'Подключение и параметры хранения' },
  { id: 'system/logs', label: 'Логирование', icon: ScrollText, description: 'Уровни и параметры журналирования' },
  { id: 'system/security', label: 'Безопасность', icon: ShieldCheck, description: 'Защита данных и ограничения' },
  { id: 'system/maintenance', label: 'Обслуживание', icon: Wrench, description: 'Сервисные операции платформы' },
  { id: 'system/general', label: 'Система', icon: Activity, description: 'Квоты и системные расписания' },
];

interface SettingsPageProps {
  overlay?: boolean;
  onClose?: () => void;
}

export const SettingsPage: FC<SettingsPageProps> = ({ overlay = false, onClose }) => {
  const { pathname, navigate } = useRouter();
  const user = useAuthStore((state) => state.user);
  const setTitle = usePageTitleStore((state) => state.setTitle);
  const mayViewUsers = canUseAdminControlPlane(user, PERMISSIONS.IAM_USERS_VIEW);
  const mayManageUsers = canUseAdminControlPlane(user, PERMISSIONS.IAM_USERS_MANAGE);
  const mayViewRoles = canUseAdminControlPlane(user, PERMISSIONS.IAM_ROLES_VIEW);
  const mayManageRoles = canUseAdminControlPlane(user, PERMISSIONS.IAM_ROLES_MANAGE);
  const mayViewSystem = canUseAdminControlPlane(user, PERMISSIONS.SYSTEM_SETTINGS_VIEW);

  useEffect(() => {
    if (overlay) return undefined;
    setTitle(null);
    return () => setTitle(null);
  }, [overlay, setTitle]);

  const navItems: NavItemDef[] = [
    { id: 'profile', label: 'Общее', icon: SettingsIcon, description: 'Профиль, внешний вид и пароль' },
    ...(mayViewSystem ? SYSTEM_ITEMS : []),
  ];

  const relativePath = overlay
    ? 'profile'
    : pathname === '/users' || pathname.startsWith('/users/')
      ? pathname.slice(1)
      : pathname === '/access'
        ? 'access'
        : 'profile';
  const routeTabId = relativePath.startsWith('users')
    ? 'users'
    : relativePath.startsWith('access')
      ? 'access'
      : relativePath;
  const isIamManagementRoute = !overlay && (
    relativePath === 'users'
    || relativePath.startsWith('users/')
    || relativePath === 'access'
  );
  const [activeSettingsTabId, setActiveSettingsTabId] = useState(() => (
    routeTabId === 'profile' || SYSTEM_ITEMS.some((item) => item.id === routeTabId)
      ? routeTabId
      : 'profile'
  ));
  const activeTabId = isIamManagementRoute ? routeTabId : activeSettingsTabId;
  const contentPath = isIamManagementRoute ? relativePath : activeSettingsTabId;
  const activeItem = navItems.find((item) => item.id === activeTabId);

  useEffect(() => {
    if (!isIamManagementRoute && activeSettingsTabId.startsWith('system/') && !mayViewSystem) {
      setActiveSettingsTabId('profile');
    }
  }, [activeSettingsTabId, isIamManagementRoute, mayViewSystem]);

  const closeSettings = useCallback(() => {
    if (onClose) {
      onClose();
      return;
    }
    navigate('/chat');
  }, [navigate, onClose]);
  const changeSettingsTab = useCallback((id: string) => setActiveSettingsTabId(id), []);

  const renderSystemPanel = () => {
    if (!mayViewSystem) return <AccessDenied permission={PERMISSIONS.SYSTEM_SETTINGS_VIEW} />;
    const content = (() => {
      switch (contentPath) {
        case 'system/llm': return <LlmConnectionPanel />;
        case 'system/agents': return <AgentConfigPanel />;
        case 'system/db': return <DatabasePanel />;
        case 'system/logs': return <LoggingPanel />;
        case 'system/maintenance': return <MaintenancePanel />;
        case 'system/security': return <SecurityPanel />;
        case 'system/general': return <GeneralSettingsPanel />;
        default: return null;
      }
    })();
    return content ? <>{content}<SettingsActions /></> : null;
  };

  const renderContent = () => {
    if (contentPath === 'profile') {
      return <div data-settings-profile><ProfileSettingsPage /></div>;
    }
    if (contentPath === 'users') {
      return mayViewUsers ? <UsersPage canManage={mayManageUsers} /> : <AccessDenied permission={PERMISSIONS.IAM_USERS_VIEW} />;
    }
    const userMatch = contentPath.match(/^users\/([a-f0-9-]+)$/i);
    if (userMatch) {
      return mayViewUsers
        ? <UserDetailsPage userId={userMatch[1]} canManage={mayManageUsers} />
        : <AccessDenied permission={PERMISSIONS.IAM_USERS_VIEW} />;
    }
    if (contentPath === 'access') {
      return mayViewRoles ? <RolesPage canManage={mayManageRoles} /> : <AccessDenied permission={PERMISSIONS.IAM_ROLES_VIEW} />;
    }
    if (contentPath.startsWith('system/')) return renderSystemPanel();
    return (
      <section role="alert">
        <h1>Раздел настроек не найден</h1>
        <button type="button" onClick={() => setActiveSettingsTabId('profile')}>К профилю</button>
      </section>
    );
  };

  return (
    <SettingsShell
      navItems={navItems}
      activeTabId={activeTabId}
      onTabChange={changeSettingsTab}
      pageTitle={isIamManagementRoute ? '' : (activeItem?.label ?? 'Настройки')}
      pageDescription=""
      hideSidebar={isIamManagementRoute}
      flushPageContent={relativePath === 'users' || relativePath.startsWith('users/') || relativePath === 'access'}
      pageContentAs={isIamManagementRoute ? 'div' : 'main'}
      presentation={isIamManagementRoute ? 'page' : 'dialog'}
      dialogTitle="Настройки"
      onClose={isIamManagementRoute ? undefined : closeSettings}
    >
      {renderContent()}
    </SettingsShell>
  );
};
