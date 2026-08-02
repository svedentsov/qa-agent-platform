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

  var systemColorMode = 'light';
  try {
    if (
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-color-scheme: dark)').matches
    ) {
      systemColorMode = 'dark';
    }
  } catch (error) {
    systemColorMode = 'light';
  }

  try {
    var rawThemeState = window.localStorage.getItem('ui-theme-storage');
    var themeState = rawThemeState ? JSON.parse(rawThemeState) : null;
    var savedTheme = themeState && themeState.state ? themeState.state : null;
    var isLoginPage = /^\/login\/?$/.test(window.location.pathname);
    var colorMode = isLoginPage
      ? 'light'
      : savedTheme && (savedTheme.colorMode === 'dark' || savedTheme.colorMode === 'light')
        ? savedTheme.colorMode
        : systemColorMode;
    var theme = savedTheme && typeof savedTheme.theme === 'string' ? savedTheme.theme : 'default';
    document.documentElement.setAttribute('data-color-mode', colorMode);
    document.documentElement.setAttribute('data-theme', theme);
  } catch (error) {
    document.documentElement.setAttribute(
      'data-color-mode',
      /^\/login\/?$/.test(window.location.pathname) ? 'light' : systemColorMode
    );
    document.documentElement.setAttribute('data-theme', 'default');
  }
})();
