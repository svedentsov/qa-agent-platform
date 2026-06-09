[CmdletBinding()]
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$UserId = "codex-openai-check",
    [string]$TemplateKey = "table-description-page",
    [string]$OpenAiProfileId = "",
    [string]$SourcePageId = "",
    [int]$TimeoutSeconds = 240,
    [switch]$AllowMissingTokenUsage
)

$ErrorActionPreference = "Stop"

function Fail {
    param(
        [string]$Message,
        [int]$Code = 1
    )

    Write-Host ("ОШИБКА: {0}" -f $Message)
    exit $Code
}

function Warn {
    param([string]$Message)
    Write-Host ("ПРЕДУПРЕЖДЕНИЕ: {0}" -f $Message)
}

function Get-PropertyValue {
    param(
        [object]$Object,
        [string]$Name
    )

    if ($null -eq $Object) {
        return $null
    }
    if ($Object -is [System.Collections.IDictionary]) {
        if ($Object.Contains($Name)) {
            return $Object[$Name]
        }
        return $null
    }

    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property) {
        return $null
    }
    return $property.Value
}

function Get-StringValue {
    param([object]$Value)
    if ($null -eq $Value) {
        return ""
    }
    return [string]$Value
}

function Get-ObjectStringProperty {
    param(
        [object]$Object,
        [string]$Name
    )

    return Get-StringValue (Get-PropertyValue $Object $Name)
}

function As-Array {
    param([object]$Value)

    if ($null -eq $Value) {
        return @()
    }
    if ($Value -is [string]) {
        return @($Value)
    }
    if ($Value -is [System.Collections.IEnumerable]) {
        return @($Value)
    }
    return @($Value)
}

function To-Long {
    param([object]$Value)

    if ($null -eq $Value) {
        return 0L
    }
    try {
        return [long]$Value
    } catch {
        return 0L
    }
}

function Get-LlmConfig {
    param([object]$Profile)

    $publishedVersion = Get-PropertyValue $Profile "publishedVersion"
    $config = Get-PropertyValue $publishedVersion "config"
    return Get-PropertyValue $config "llm"
}

function Is-OpenAiProfile {
    param([object]$Profile)

    $llm = Get-LlmConfig $Profile
    $provider = Get-ObjectStringProperty $llm "provider"
    return $provider.Equals("OPENAI", [System.StringComparison]::OrdinalIgnoreCase)
}

function Get-ProfileModel {
    param([object]$Profile)

    $llm = Get-LlmConfig $Profile
    $model = Get-ObjectStringProperty $llm "model"
    if ([string]::IsNullOrWhiteSpace($model)) {
        $model = Get-ObjectStringProperty $llm "modelName"
    }
    return $model
}

function Select-OpenAiProfile {
    param([object[]]$Profiles)

    if (-not [string]::IsNullOrWhiteSpace($OpenAiProfileId)) {
        $selected = $Profiles | Where-Object { (Get-ObjectStringProperty $_ "id") -eq $OpenAiProfileId } | Select-Object -First 1
        if ($null -eq $selected) {
            Fail ("Профиль OpenAI не найден: {0}" -f $OpenAiProfileId) 3
        }
        if (-not (Is-OpenAiProfile $selected)) {
            Fail ("Выбранный профиль не настроен с llm.provider=OPENAI: {0}" -f $OpenAiProfileId) 3
        }
        return $selected
    }

    $Profiles |
        Where-Object { (Get-ObjectStringProperty $_ "status").Equals("ACTIVE", [System.StringComparison]::OrdinalIgnoreCase) } |
        Where-Object { Is-OpenAiProfile $_ } |
        Select-Object -First 1
}

function Invoke-Api {
    param(
        [string]$Method,
        [string]$Path,
        [object]$Body = $null
    )

    $uri = ("{0}{1}" -f $script:ApiBase, $Path)
    $headers = @{
        "Accept" = "application/json"
        "X-User-Id" = $UserId
    }
    $parameters = @{
        Method = $Method
        Uri = $uri
        Headers = $headers
        TimeoutSec = $TimeoutSeconds
    }
    if ($null -ne $Body) {
        $parameters["ContentType"] = "application/json; charset=utf-8"
        $parameters["Body"] = ($Body | ConvertTo-Json -Depth 40)
    }

    try {
        return Invoke-RestMethod @parameters
    } catch {
        Fail ("HTTP {0} {1} завершился ошибкой: {2}" -f $Method, $Path, $_.Exception.Message) 4
    }
}

function New-CheckPage {
    $stamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $content = @"
# Проверочная фикстура таблицы payment

Таблица payment хранит данные жизненного цикла платежей для сверки операций и анализа обращений поддержки.

Колонки:
- payment_id: UUID, первичный ключ.
- status: текущее состояние. Допустимые значения: CREATED, AUTHORIZED, CAPTURED, FAILED, REFUNDED.
- amount_minor: целочисленная сумма в минимальных денежных единицах.
- currency: код валюты ISO 4217.
- created_at: время создания платежа.
- updated_at: время последнего изменения платежа.

Правила:
- status обязателен.
- amount_minor должен быть больше нуля.
- currency обязателен для каждого платежа.
"@
    $page = @{
        title = "Проверочная страница артефактного агента OpenAI $stamp"
        content = $content
        status = "PENDING"
        testModelSource = $true
        requirementType = "FUNCTIONAL"
        requirementPriority = "MEDIUM"
    }

    return Invoke-Api "POST" "/knowledge-base" $page
}

function Get-StringList {
    param([object]$Value)

    return @(As-Array $Value | ForEach-Object { Get-StringValue $_ } | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
}

$normalizedBaseUrl = $BaseUrl.TrimEnd("/")
if ($normalizedBaseUrl.EndsWith("/api/v1", [System.StringComparison]::OrdinalIgnoreCase)) {
    $script:ApiBase = $normalizedBaseUrl
    $rootUrl = $normalizedBaseUrl.Substring(0, $normalizedBaseUrl.Length - "/api/v1".Length)
} else {
    $rootUrl = $normalizedBaseUrl
    $script:ApiBase = ("{0}/api/v1" -f $normalizedBaseUrl)
}

if (-not "true".Equals($env:OPENAI_ENABLED, [System.StringComparison]::OrdinalIgnoreCase)) {
    Warn "OPENAI_ENABLED не равен true в текущей оболочке. Убедитесь, что процесс серверной части запущен с включенным OpenAI."
}

try {
    $health = Invoke-RestMethod -Method "GET" -Uri ("{0}/actuator/health" -f $rootUrl) -TimeoutSec $TimeoutSeconds
} catch {
    Fail ("Проверка состояния серверной части завершилась ошибкой: {0}" -f $_.Exception.Message) 4
}
if (-not (Get-ObjectStringProperty $health "status").Equals("UP", [System.StringComparison]::OrdinalIgnoreCase)) {
    Fail ("Серверная часть не находится в состоянии UP: {0}" -f ($health | ConvertTo-Json -Depth 8)) 4
}

$profiles = @(Invoke-Api "GET" "/knowledge/decomposition-profiles")
$profile = Select-OpenAiProfile $profiles
if ($null -eq $profile) {
    Fail "Не найден активный профиль декомпозиции с llm.provider=OPENAI." 3
}

$profileModel = Get-ProfileModel $profile
if ([string]::IsNullOrWhiteSpace($profileModel) -and [string]::IsNullOrWhiteSpace($env:OPENAI_MODEL)) {
    Fail "В выбранном профиле OpenAI нет llm.model/modelName, а OPENAI_MODEL не задан." 3
}

$templates = @(Invoke-Api "GET" "/knowledge/artifact-agent/templates")
$template = $templates |
    Where-Object { (Get-ObjectStringProperty $_ "key") -eq $TemplateKey } |
    Where-Object { [bool](Get-PropertyValue $_ "enabled") } |
    Select-Object -First 1
if ($null -eq $template) {
    Fail ("Включенный шаблон артефакта не найден по ключу: {0}" -f $TemplateKey) 3
}

if ([string]::IsNullOrWhiteSpace($SourcePageId)) {
    $sourcePage = New-CheckPage
    $SourcePageId = Get-ObjectStringProperty $sourcePage "id"
    if ([string]::IsNullOrWhiteSpace($SourcePageId)) {
        Fail "Проверочная страница базы знаний была создана без id." 4
    }
}

$skills = @(Invoke-Api "GET" "/knowledge/artifact-agent/skills")
$validators = @(Invoke-Api "GET" "/knowledge/artifact-agent/validators")
$skillKeys = @($skills | ForEach-Object { Get-ObjectStringProperty $_ "key" } | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })
$validatorKeys = @($validators | ForEach-Object { Get-ObjectStringProperty $_ "key" } | Where-Object { -not [string]::IsNullOrWhiteSpace($_) })

if ($skillKeys.Count -eq 0) {
    Warn "Активные навыки артефакта не вернулись; предпросмотр будет запущен с пустым явным выбором навыков."
}
if ($validatorKeys.Count -eq 0) {
    Warn "Активные проверки артефакта не вернулись; предпросмотр будет запущен с пустым явным выбором проверок."
}

$stamp = Get-Date -Format "yyyyMMddHHmmss"
$request = @{
    sourcePageIds = @($SourcePageId)
    sourceFileIds = @()
    sourceMode = "PAGE"
    options = @{
        skillKeys = $skillKeys
        validatorKeys = $validatorKeys
        forceDecomposition = $true
        decompositionProfileId = (Get-ObjectStringProperty $profile "id")
        idempotencyKey = ("openai-artifact-check:{0}:{1}" -f $SourcePageId, $stamp)
    }
}

$templateId = Get-ObjectStringProperty $template "id"
$response = Invoke-Api "POST" ("/knowledge/artifact-agent/templates/{0}/runs/preview" -f $templateId) $request

$run = Get-PropertyValue $response "run"
$artifact = Get-PropertyValue $response "artifact"
$validationResults = @(As-Array (Get-PropertyValue $response "validationResults"))
$citations = @(As-Array (Get-PropertyValue $response "citations"))
$events = @(As-Array (Get-PropertyValue $response "events"))
$decompositionRunIds = Get-StringList (Get-PropertyValue $run "decompositionRunIds")

$decompositionRuns = @()
foreach ($decompositionRunId in $decompositionRunIds) {
    $decompositionRuns += Invoke-Api "GET" ("/knowledge/decomposition-runs/{0}" -f $decompositionRunId)
}

$artifactTokenInput = To-Long (Get-PropertyValue $run "tokenInput")
$artifactTokenOutput = To-Long (Get-PropertyValue $run "tokenOutput")
$decompositionTokenInput = 0L
$decompositionTokenOutput = 0L
foreach ($decompositionRun in $decompositionRuns) {
    $decompositionTokenInput += To-Long (Get-PropertyValue $decompositionRun "tokenInput")
    $decompositionTokenOutput += To-Long (Get-PropertyValue $decompositionRun "tokenOutput")
}

if (-not $AllowMissingTokenUsage) {
    if (($artifactTokenInput + $artifactTokenOutput + $decompositionTokenInput + $decompositionTokenOutput) -le 0) {
        Fail "Проверочный запуск завершился, но расход токенов равен нулю на запуске артефакта и запусках декомпозиции." 5
    }
}

$summary = [ordered]@{
    status = "завершено"
    baseUrl = $rootUrl
    profileId = Get-ObjectStringProperty $profile "id"
    profileName = Get-ObjectStringProperty $profile "name"
    profileVersionId = Get-ObjectStringProperty $profile "publishedVersionId"
    model = $(if (-not [string]::IsNullOrWhiteSpace($profileModel)) { $profileModel } else { $env:OPENAI_MODEL })
    templateId = $templateId
    templateKey = Get-ObjectStringProperty $template "key"
    sourcePageId = $SourcePageId
    runId = Get-ObjectStringProperty $run "id"
    runStatus = Get-ObjectStringProperty $run "status"
    qualityStatus = Get-ObjectStringProperty $run "qualityStatus"
    qualityScore = Get-PropertyValue $run "qualityScore"
    artifactTokenInput = $artifactTokenInput
    artifactTokenOutput = $artifactTokenOutput
    decompositionTokenInput = $decompositionTokenInput
    decompositionTokenOutput = $decompositionTokenOutput
    decompositionRuns = @($decompositionRuns | ForEach-Object {
        [ordered]@{
            id = Get-ObjectStringProperty $_ "id"
            status = Get-ObjectStringProperty $_ "status"
            qualityStatus = Get-ObjectStringProperty $_ "qualityStatus"
            tokenInput = To-Long (Get-PropertyValue $_ "tokenInput")
            tokenOutput = To-Long (Get-PropertyValue $_ "tokenOutput")
        }
    })
    artifactId = Get-ObjectStringProperty $artifact "id"
    artifactTitle = Get-ObjectStringProperty $artifact "title"
    validationResultCount = $validationResults.Count
    citationCount = $citations.Count
    eventStages = @($events | ForEach-Object { Get-ObjectStringProperty $_ "stage" })
}

$summary | ConvertTo-Json -Depth 20

