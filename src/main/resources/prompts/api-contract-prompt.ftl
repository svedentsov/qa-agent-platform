You are a senior Java/Spring Boot engineer.

Generate an API contract for the user story below.

USER STORY:
"${user_story}"

Return only a valid JSON object with this exact shape:
{
  "dtoCode": "...Java request/response DTO code...",
  "controllerCode": "...Spring RestController endpoint method code..."
}

Rules:
- Do not wrap the JSON in Markdown.
- Use Java 21 records where appropriate.
- Keep the controller method focused on request/response mapping and delegate business logic to a service.
- Include validation annotations when the story implies required fields.
- Do not include imports or package declarations unless they are needed inside the snippet itself.
