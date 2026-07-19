<!DOCTYPE html>
<html lang="ru">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <link rel="icon" type="image/svg+xml" href="/assets/favicon.svg">
    <title>QA Agent Platform</title>
    <script>
        (function () {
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
                document.documentElement.style.colorScheme = colorMode;
            } catch (error) {
                document.documentElement.setAttribute('data-color-mode', 'light');
                document.documentElement.setAttribute('data-theme', 'default');
            }
        })();
    </script>

    <#--
      Эта секция теперь едина и для разработки, и для продакшена.
      Vite Dev Server автоматически перехватит <script type="module" src="/src/main.tsx">
      и внедрит все необходимое для HMR и React Fast Refresh.
      В production-сборке Spring Boot будет отдавать статические файлы из /static/assets.
    -->
    <#if isDevelopmentMode>
        <#--
          В режиме разработки Vite Dev Server сам инжектирует все необходимые скрипты,
          когда видит ссылку на точку входа /src/main.tsx.
          Никаких ручных вставок @vite/client или @react-refresh не требуется.
        -->
        <script type="module" src="http://localhost:5173/src/main.tsx"></script>
    <#else>
        <#--
          Режим Production: подключаем скомпилированные и версионированные ассеты.
          Пути абсолютные, так как Spring Boot будет отдавать их из директории static.
        -->
        <#assign assetVersionSuffix = "">
        <#if assetVersion?? && assetVersion?has_content>
            <#assign assetVersionSuffix = "?v=" + assetVersion>
        </#if>
        <link rel="stylesheet" href="/assets/main.css${assetVersionSuffix}">
        <script type="module" defer src="/assets/main.js${assetVersionSuffix}"></script>
    </#if>
</head>
<body>
    <noscript>Для работы приложения нужно включить JavaScript.</noscript>
    <div id="app-root">
        <#--
          Этот скелетный загрузчик будет виден пользователю короткое время,
          пока React-приложение загружается и инициализируется.
          Это улучшает воспринимаемую производительность (Perceived Performance).
        -->
        <div class="app-boot-loader" style="display: flex; justify-content: center; align-items: center; height: 100vh;">
            <div style="width: 2rem; height: 2rem; border: 0.25em solid currentColor; border-right-color: transparent; border-radius: 50%; animation: spinner-border .75s linear infinite;" role="status">
                <span style="position: absolute; width: 1px; height: 1px; padding: 0; margin: -1px; overflow: hidden; clip: rect(0, 0, 0, 0); white-space: nowrap; border-width: 0;">Загрузка...</span>
            </div>
        </div>
        <style>
            .app-boot-loader { background-color: #fff; color: #333; }
            html[data-color-mode="dark"] .app-boot-loader { background-color: #171a21; color: #d8dde7; }
            @keyframes spinner-border {
              to { transform: rotate(360deg); }
            }
        </style>
    </div>
    <!-- === КОРНЕВОЙ ЭЛЕМЕНТ ДЛЯ ПОРТАЛОВ === -->
    <div id="tooltip-root" style="position: fixed; left: 0; top: 0; z-index: 9999;"></div>
</body>
</html>
