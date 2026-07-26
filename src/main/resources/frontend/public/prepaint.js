(function () {
  'use strict';

  try {
    var rawSidebarState = window.localStorage.getItem('sidebar-state');
    var sidebarState = rawSidebarState ? JSON.parse(rawSidebarState) : null;
    if (sidebarState && sidebarState.state && sidebarState.state.isCollapsed === true) {
      document.documentElement.classList.add('sidebar-collapsed', 'sidebar-initial-collapsed');
    }
  } catch (error) {
    document.documentElement.classList.remove('sidebar-collapsed', 'sidebar-initial-collapsed');
  }

  try {
    var rawThemeState = window.localStorage.getItem('ui-theme-storage');
    var themeState = rawThemeState ? JSON.parse(rawThemeState) : null;
    var savedTheme = themeState && themeState.state ? themeState.state : null;
    var colorMode = savedTheme && savedTheme.colorMode === 'dark' ? 'dark' : 'light';
    var theme = savedTheme && typeof savedTheme.theme === 'string' ? savedTheme.theme : 'default';
    document.documentElement.setAttribute('data-color-mode', colorMode);
    document.documentElement.setAttribute('data-theme', theme);
  } catch (error) {
    document.documentElement.setAttribute('data-color-mode', 'light');
    document.documentElement.setAttribute('data-theme', 'default');
  }
})();
