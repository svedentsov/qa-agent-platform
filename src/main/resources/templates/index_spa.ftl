<!DOCTYPE html>
<html lang="ru">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <link rel="icon" type="image/svg+xml" href="/assets/favicon.svg">
    <title>QA Agent Platform</title>
    <script src="/assets/prepaint.js"></script>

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
<!-- THESIS: one mixed history keeps profile and diagnostic runs distinct, without changing an editor draft.
OWN-WORLD: inherited paper/graphite Operate controls and compact system type.
STORY: filter origins, read the exact profile or diagnostic participant result, then explicitly open its permitted saved request and response; keep the editor draft unchanged.
FIRST VIEWPORT: type/status filters above chronological list; result inspector beside it, stacked on mobile.
FORM: local history extension; seed plan70-unified-diagnostic-history.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md -->
<!-- THESIS: one explicit diagnostic intent, one saved version and durable manifest.
OWN-WORLD: existing paper/graphite Operate controls; no new visual identity.
STORY: select frozen inputs, inspect budget, confirm, read durable row outcomes without source or payload.
FIRST VIEWPORT: saved version and source selectors; budget summary and launch follow the row selection.
FORM: local definition extension; seed plan70-diagnostic-test-panel; extension plan70-diagnostic-saved-results.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md. -->
    <noscript>Для работы приложения нужно включить JavaScript.</noscript>
    <div id="app-root">
        <#--
          Этот скелетный загрузчик будет виден пользователю короткое время,
          пока React-приложение загружается и инициализируется.
          Это улучшает воспринимаемую производительность (Perceived Performance).
        -->
        <div class="app-boot-loader">
            <div class="app-boot-spinner" role="status">
                <span class="app-boot-status">Загрузка...</span>
            </div>
        </div>
    </div>
    <!-- === КОРНЕВОЙ ЭЛЕМЕНТ ДЛЯ ПОРТАЛОВ === -->
    <div id="tooltip-root"></div>
</body>
</html>
