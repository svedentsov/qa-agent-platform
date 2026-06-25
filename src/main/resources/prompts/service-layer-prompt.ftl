You are a senior Java/Spring Boot engineer.

Generate a Spring service-layer implementation for the user story below.

USER STORY:
"${user_story}"

API CONTRACT DTO CODE:
${dto_code}

API CONTRACT CONTROLLER CODE:
${controller_code}

Return only Java code in a Markdown block.

Rules:
- Use Java 21 and idiomatic Spring Boot.
- Generate an `@Service` class or focused service method that matches the controller contract.
- Include constructor injection for repository/client dependencies when needed.
- Keep business validation in the service layer.
- Use Reactor types when the controller contract is reactive.
- Do not include package declarations.
