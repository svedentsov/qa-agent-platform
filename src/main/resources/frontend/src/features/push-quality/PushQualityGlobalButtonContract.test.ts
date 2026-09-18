import { readFileSync, readdirSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const featureDirectory = resolve(process.cwd(), 'src/features/push-quality');

const readFeatureFile = (fileName: string): string => readFileSync(
  resolve(featureDirectory, fileName),
  'utf8',
);

const readPlatformButtonStyles = (): string => readFileSync(
  resolve(process.cwd(), 'src/components/elements/Button.module.css'),
  'utf8',
);

const readGlobalStyles = (): string => readFileSync(
  resolve(process.cwd(), 'src/index.css'),
  'utf8',
);

const readSharedStyles = (relativePath: string): string => readFileSync(
  resolve(process.cwd(), `src/${relativePath}`),
  'utf8',
);

const productionComponents = readdirSync(featureDirectory)
  .filter(fileName => fileName.endsWith('.tsx'))
  .filter(fileName => !fileName.includes('.test.'))
  .filter(fileName => !fileName.includes('.testHarness.'));

describe('Push Quality global button contract', () => {
  it('does not bypass the shared Button component with native button markup', () => {
    const violations = productionComponents.flatMap((fileName) => {
      const source = readFileSync(resolve(featureDirectory, fileName), 'utf8');
      return source.includes('<button') ? [fileName] : [];
    });

    expect(violations).toEqual([]);
  });

  it('keeps the module adapter connected to the platform Button', () => {
    const source = readFileSync(
      resolve(featureDirectory, 'PushQualityPlatformUi.tsx'),
      'utf8',
    );

    expect(source).toContain('Button as PlatformButton');
    expect(source).toContain('<PlatformButton');
  });

  it('keeps the dataset run action readable beside both selectors', () => {
    const source = readFeatureFile('PushDatasetsPage.module.css');
    const runActionRule = source.match(
      /\.runActions \.primaryAction\s*\{[^}]*\}/s,
    )?.[0] ?? '';

    expect(runActionRule).toContain('min-width: max-content');
    expect(runActionRule).toContain('flex-shrink: 0');
    expect(runActionRule).toContain('white-space: nowrap');
  });

  it('keeps platform buttons at the global 32px height in every browser mode', () => {
    const buttonSource = readPlatformButtonStyles();
    const globalSource = readGlobalStyles();
    const fixedHeightRule = globalSource.match(
      /body :is\(button, a, \[role="button"\]\)\[data-button-height="32"\]\s*\{[^}]*\}/s,
    )?.[0] ?? '';

    expect(globalSource).toContain('--button-height: 32px');
    expect(fixedHeightRule).toContain('height: var(--button-height) !important');
    expect(fixedHeightRule).toContain('min-height: var(--button-height) !important');
    expect(fixedHeightRule).toContain('max-height: var(--button-height) !important');
    expect(buttonSource).not.toContain('@media (pointer: coarse)');
    expect(buttonSource).not.toContain('@media (max-width: 767px)');
  });

  it('keeps standard button and menu icons on the shared visual rhythm', () => {
    const globalSource = readGlobalStyles();
    const buttonSource = readPlatformButtonStyles();
    const toolbarSource = readSharedStyles(
      'components/table-toolbar/atoms/TableToolbarButton.module.css',
    );
    const filterButtonSource = readSharedStyles(
      'components/table-toolbar/atoms/FilterButton.module.css',
    );
    const sortControlSource = readSharedStyles(
      'components/table-toolbar/molecules/TableSortControl.module.css',
    );
    const menuSource = readSharedStyles(
      'components/menu/styles/Menu.module.css',
    );
    const sidebarToggleSource = readSharedStyles(
      'components/containers/SidebarToggleButton.module.css',
    );
    const sidebarToggleComponent = readSharedStyles(
      'components/containers/SidebarToggleButton.tsx',
    );
    const paginationSource = readSharedStyles(
      'components/table/molecules/TablePagination.module.css',
    );
    const paginationComponent = readSharedStyles(
      'components/table/molecules/TablePagination.tsx',
    );
    const tableSource = readSharedStyles(
      'components/table/styles/Table.module.css',
    );
    const tableSortIcon = readSharedStyles(
      'components/table/atoms/TableSortIcon.tsx',
    );
    const columnSettings = readSharedStyles(
      'components/table/molecules/TableColumnSettings.tsx',
    );
    const filterDropdown = readSharedStyles(
      'components/table-toolbar/molecules/FilterDropdown.tsx',
    );
    const projectSidebarCreateButton = readSharedStyles(
      'components/project-sidebar/atoms/ProjectSidebarCreateButton.tsx',
    );
    const projectSidebarStyles = readSharedStyles(
      'components/project-sidebar/styles/ProjectSidebar.module.css',
    );
    const navigationActions = readSharedStyles(
      'components/navigation-list/molecules/NavigationItemActions.module.css',
    );
    const sharedItemActions = readSharedStyles(
      'components/shared/molecules/ItemActions.module.css',
    );
    const modalComponent = readSharedStyles('components/Modal.tsx');
    const modalStyles = readSharedStyles('components/Modal.module.css');
    const modalOverlayComponent = readSharedStyles('components/ModalOverlay.tsx');
    const modalOverlayStyles = readSharedStyles('components/ModalOverlay.module.css');
    const detailsDrawerSource = readSharedStyles('components/details-drawer/DetailsDrawer.tsx');
    const detailPanelStyles = readSharedStyles(
      'components/containers/DetailPanel.module.css',
    );

    expect(globalSource).toContain('--button-icon-size: 16px');
    expect(globalSource).toContain('--menu-item-icon-size: var(--button-icon-size)');
    expect(buttonSource).toMatch(
      /\.button > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(buttonSource).toMatch(
      /\.spinner\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(buttonSource).not.toMatch(
      /\.button(?:Small|Large)[^{]*(?:\.iconGraphic|> svg)\s*\{[^}]*(?:14px|20px)/s,
    );
    expect(toolbarSource).toMatch(
      /\.button > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(filterButtonSource).toMatch(
      /\.button > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(sortControlSource).toMatch(
      /\.option > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(menuSource).toMatch(
      /\.menuButton > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(menuSource).toMatch(
      /\.menuItemIcon > svg\s*\{[^}]*width:\s*100%;[^}]*height:\s*100%;/s,
    );
    expect(sidebarToggleSource).toMatch(
      /\.button > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(sidebarToggleComponent).toContain('<PanelLeft size={16}');
    expect(paginationSource).toMatch(
      /\.numberedArrowButton > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(paginationComponent).not.toMatch(/<Chevron(?:Left|Right) size=\{14\}/);
    expect(tableSource).toMatch(
      /\.sortIcon\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(tableSortIcon).not.toContain('size={14}');
    expect(columnSettings).toContain('<RotateCcw size={16}');
    expect(filterDropdown).toContain('<X size={16} />');
    expect(projectSidebarCreateButton).not.toContain('size={20}');
    expect(projectSidebarStyles).toMatch(
      /\.addButton > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    for (const actionMenuSource of [navigationActions, sharedItemActions]) {
      expect(actionMenuSource).toMatch(
        /\.menuIcon\s*\{[^}]*width:\s*var\(--menu-item-icon-size\);[^}]*height:\s*var\(--menu-item-icon-size\);/s,
      );
      expect(actionMenuSource).toMatch(
        /\.menuIcon svg\s*\{[^}]*width:\s*var\(--menu-item-icon-size\);[^}]*height:\s*var\(--menu-item-icon-size\);/s,
      );
    }
    for (const closeComponentSource of [
      modalComponent,
      modalOverlayComponent,
    ]) {
      expect(closeComponentSource).not.toMatch(/<X[^>]*size=\{20\}/);
      expect(closeComponentSource).toMatch(/<X[^>]*size=\{16\}/);
    }
    expect(detailsDrawerSource).toContain('icon={<X aria-hidden="true" />}');
    for (const closeButtonStyles of [
      modalStyles,
      modalOverlayStyles,
      detailPanelStyles,
    ]) {
      expect(closeButtonStyles).toMatch(
        /\.closeButton > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
      );
    }
  });

  it('does not locally shrink row action icons below the sort-direction reference', () => {
    const rowWorkspace = readFeatureFile('PushQualityRowNextWorkspace.tsx');
    const payloadViewer = readFeatureFile('PushLlmExchangeViewer.tsx');
    const rowActions = readFeatureFile('usePushRowExecutionActions.tsx');
    const pageStyles = readFeatureFile('PushQualityPage.module.css');
    const sharedRowActions = readSharedStyles(
      'components/menu/organisms/RowActionsMenu.tsx',
    );

    expect(rowWorkspace).toContain('<PushLlmExchangeViewer');
    expect(payloadViewer).toContain('<WrapText size={16}');
    expect(rowActions).not.toMatch(/<(?:Play|RefreshCw|Square) size=\{14\}/);
    expect(sharedRowActions).not.toMatch(
      /<(?:Pencil|Copy|Trash2|MoreVertical) size=\{14\}/,
    );
    expect(pageStyles).toMatch(
      /\.historyFlowIcon > svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
    expect(pageStyles).toMatch(
      /\.metricDistributionBucket svg\s*\{[^}]*width:\s*var\(--button-icon-size\);[^}]*height:\s*var\(--button-icon-size\);/s,
    );
  });
});
