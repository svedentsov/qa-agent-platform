import {
  createContext,
  useContext,
  useMemo,
  type ComponentPropsWithoutRef,
  type FC,
  type ReactNode,
} from 'react';

export interface AppHeaderLayout {
  compact?: boolean;
  sticky?: boolean;
}

const AppHeaderLayoutContext = createContext<AppHeaderLayout>({});

export interface AppHeaderLayoutProviderProps extends AppHeaderLayout {
  children: ReactNode;
}

/**
 * Sets the default header layout for a route group while preserving explicit
 * page-level overrides.
 */
export const AppHeaderLayoutProvider: FC<AppHeaderLayoutProviderProps> = ({
  compact,
  sticky,
  children,
}) => {
  const inheritedLayout = useContext(AppHeaderLayoutContext);
  const layout = useMemo(() => ({
    compact: compact ?? inheritedLayout.compact,
    sticky: sticky ?? inheritedLayout.sticky,
  }), [compact, inheritedLayout.compact, inheritedLayout.sticky, sticky]);

  return (
    <AppHeaderLayoutContext.Provider value={layout}>
      {children}
    </AppHeaderLayoutContext.Provider>
  );
};

export const useAppHeaderLayout = (): AppHeaderLayout => useContext(AppHeaderLayoutContext);

export interface AppHeaderProps extends ComponentPropsWithoutRef<'header'> {
  /**
   * Uses the fixed-height application header layout shared with the chat page.
   * Leave disabled for page headers that need a naturally sized stacked layout.
   */
  compact?: boolean;
  /** Keeps the header pinned to the top of its scrolling container. */
  sticky?: boolean;
}

/**
 * Global application-header shell.
 *
 * Feature headers provide their own leading content and actions, while this
 * component owns the shared header contract and the compact layout switch.
 */
export const AppHeader: FC<AppHeaderProps> = ({
  compact,
  sticky,
  children,
  ...headerProps
}) => {
  const sectionLayout = useAppHeaderLayout();
  const resolvedCompact = compact ?? sectionLayout.compact ?? false;
  const resolvedSticky = sticky ?? sectionLayout.sticky ?? false;

  return (
    <header
      {...headerProps}
      data-app-page-header="true"
      data-page-header-layout={resolvedCompact ? 'compact' : 'stacked'}
      data-page-header-sticky={resolvedSticky ? 'true' : undefined}
    >
      {children}
    </header>
  );
};

export default AppHeader;
