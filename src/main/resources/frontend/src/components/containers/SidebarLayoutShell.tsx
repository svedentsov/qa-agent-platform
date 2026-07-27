import {
  createContext,
  useCallback,
  useContext,
  useMemo,
  type HTMLAttributes,
  type ReactNode,
} from 'react';
import { usePersistentSidebarVisibility } from './usePersistentSidebarVisibility';
import styles from './SidebarLayoutShell.module.css';

type DataAttributes = {
  [key: `data-${string}`]: string | number | boolean | undefined;
};

export interface SidebarLayoutShellProps
  extends Omit<HTMLAttributes<HTMLDivElement>, 'children' | 'className'> {
  header: ReactNode;
  sidebar: ReactNode;
  children: ReactNode;
  className?: string;
  workspaceClassName?: string;
  contentClassName?: string;
  contentProps?: Omit<HTMLAttributes<HTMLDivElement>, 'children' | 'className'> & DataAttributes;
  defaultSidebarVisible?: boolean;
  persistenceKey: string;
}

interface SidebarLayoutContextValue {
  isSidebarVisible: boolean;
  toggleSidebar: () => void;
}

const SidebarLayoutContext = createContext<SidebarLayoutContextValue | null>(null);

export const useSidebarLayout = () => useContext(SidebarLayoutContext);

export const SidebarLayoutShell = ({
  header,
  sidebar,
  children,
  className = '',
  workspaceClassName = '',
  contentClassName = '',
  contentProps,
  defaultSidebarVisible = true,
  persistenceKey,
  ...rootProps
}: SidebarLayoutShellProps) => {
  const [isSidebarVisible, setIsSidebarVisible] = usePersistentSidebarVisibility(
    persistenceKey,
    defaultSidebarVisible,
  );
  const shellClassName = [styles.shell, className].filter(Boolean).join(' ');
  const workspaceClasses = [styles.workspace, workspaceClassName].filter(Boolean).join(' ');
  const contentClasses = [styles.content, contentClassName].filter(Boolean).join(' ');
  const toggleSidebar = useCallback(() => {
    setIsSidebarVisible((isVisible) => !isVisible);
  }, []);
  const contextValue = useMemo(
    () => ({ isSidebarVisible, toggleSidebar }),
    [isSidebarVisible, toggleSidebar],
  );

  return (
    <SidebarLayoutContext.Provider value={contextValue}>
      <div
        {...rootProps}
        data-sidebar-layout-shell="true"
        data-sidebar-layout-sidebar-visible={isSidebarVisible ? 'true' : 'false'}
        data-sidebar-layout-persistence-key={persistenceKey}
        className={shellClassName}
      >
        {header}
        <div
          data-sidebar-layout-workspace="true"
          className={workspaceClasses}
        >
          {sidebar}
          <div
            {...contentProps}
            data-sidebar-layout-content="true"
            className={contentClasses}
          >
            {children}
          </div>
        </div>
      </div>
    </SidebarLayoutContext.Provider>
  );
};

export default SidebarLayoutShell;
