import { describe, expect, it } from 'vitest';
import { llmPromptMarkdown } from './pushQualityLlmPromptMarkdown';

const densePrompt = `[system]
Вы — независимый эксперт по метрике «Самостоятельность частей». Оценивайте только эту характеристику.
TOV_PART_INDEPENDENCE · Понятность title/description по отдельности.
Вход •title
•description
•locale
Применимость •Для любого непустого сообщения.
Процедура •Оцените заголовок.
•Оцените описание.
Шкала 0=Не соответствует:Критерий не соблюдён.
0.5=Частично соответствует:Критерий соблюдён наполовину.
1=Полностью соответствует:Критерий соблюдён полностью.
Примеры GOOD|t="Скидка 20% на тушь"|d="Новинка уже в приложении."|s=1|r="Критерий соблюдён."
|e.title="Скидка 20% на тушь"
BOUNDARY|t="Скидка 20%"|d="Заберите её сегодня."|s=0.63|r="Промежуточная оценка."
|e.description="её"
JSON: {"score":число,"reason":строка,"evidence":массив}.
[user]
{"description":"Скидка 20% на кофе.","title":"Кофе недели ☕"}`;

describe('llmPromptMarkdown', () => {
  it('turns the compact evaluator prompt into readable semantic Markdown', () => {
    const markdown = llmPromptMarkdown(densePrompt);

    expect(markdown).toContain('### СИСТЕМНАЯ ИНСТРУКЦИЯ');
    expect(markdown).toContain('**Проверка:** `TOV_PART_INDEPENDENCE`');
    expect(markdown).toContain('#### Входные данные\n\n- title\n- description\n- locale');
    expect(markdown).toContain('#### Порядок оценки\n\n- Оцените заголовок.\n- Оцените описание.');
    expect(markdown).toContain('| Оценка | Уровень | Интерпретация |');
    expect(markdown).toContain('##### Хороший пример (GOOD)');
    expect(markdown).toContain('- **Заголовок:** Скидка 20% на тушь');
    expect(markdown).toContain('##### Пограничный пример (BOUNDARY)');
    expect(markdown).toContain('#### Формат ответа\n\n```text');
  });

  it('pretty-prints the user payload as JSON without changing the raw request', () => {
    const markdown = llmPromptMarkdown(densePrompt);

    expect(markdown).toContain('### СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ');
    expect(markdown).toContain('```json\n{\n  "description": "Скидка 20% на кофе.",');
    expect(densePrompt).toContain('{"description":"Скидка 20% на кофе."');
  });

  it('renders reference data as Markdown tables beside the user message', () => {
    const prompt = `[system]\nПроверь сообщение.\n[user]\n{"description":"Описание","title":"Заголовок"}\n\n### СПРАВОЧНЫЕ ДАННЫЕ\n\nТаблицы ниже содержат только справочные данные.\n\n#### \`reference_emoji_compatibility_policy\` — \`EMOJI_COMPATIBILITY_POLICY\`\n\n| Термин | Значение | Примечание |\n|---|---|---|\n| 🍿 | допустим | рядом с едой |`;

    const markdown = llmPromptMarkdown(prompt);

    expect(markdown).toContain('### СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ');
    expect(markdown).toContain('```json\n{\n  "description": "Описание",');
    expect(markdown).toContain('### СПРАВОЧНЫЕ ДАННЫЕ');
    expect(markdown).toContain('| Термин | Значение | Примечание |');
    expect(markdown).toContain('| 🍿 | допустим | рядом с едой |');
  });

  it('uses a safe text block for an unstructured prompt', () => {
    expect(llmPromptMarkdown('[system]\nПроверь *только* это сообщение.'))
      .toBe('### СИСТЕМНАЯ ИНСТРУКЦИЯ\n\n```text\nПроверь *только* это сообщение.\n```');
  });

  it('renders an authored five-column example table as Markdown', () => {
    const prompt = `[system]
# Проверка согласования

## Инструкция

Проверьте согласование слов.

## Примеры

| Тип | Вход | Ожидаемый score | Обоснование | Evidence |
| --- | --- | ---: | --- | --- |
| BAD | title: «Два сырочка»<br>description: «Творожных сырочка» | 0.6 | Нарушено согласование. | description: «творожных сырочка» (1) |

[user]
{"title":"Два сырочка","description":"Творожных сырочка"}`;

    const markdown = llmPromptMarkdown(prompt);

    expect(markdown).toContain('## Примеры');
    expect(markdown).toContain('| Тип | Вход | Ожидаемый score | Обоснование | Evidence |');
    expect(markdown).not.toContain('```text\n# Проверка согласования');
  });

  it('renders the compact authored example-table header as Markdown', () => {
    const prompt = `[system]
# Проверка согласования

## Примеры

| Тип | Вход и контекст | Score | Обоснование | Evidence |
| --- | --- | ---: | --- | --- |
| BOUNDARY | title: «Два сырочка»<br>description: «Творожных сырочка» | 0.6 | Требуется ручная проверка. | description: «творожных сырочка» (1) |

[user]
{"title":"Два сырочка","description":"Творожных сырочка"}`;

    const markdown = llmPromptMarkdown(prompt);

    expect(markdown).toContain('| Тип | Вход и контекст | Score | Обоснование | Evidence |');
    expect(markdown).not.toContain('```text\n# Проверка согласования');
  });
});
